// SPDX-License-Identifier: GPL-3.0-or-later

#include "init_boot.hpp"

#include <algorithm>
#include <array>
#include <cerrno>
#include <climits>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <map>
#include <mutex>
#include <stdexcept>
#include <string>
#include <vector>

#include <fcntl.h>
#include <sys/stat.h>
#include <unistd.h>
#include <zlib.h>

#include "lz4/lz4.h"
#include "lzmasdk/Alloc.h"
#include "lzmasdk/7zCrc.h"
#include "lzmasdk/Xz.h"
#include "lzmasdk/XzCrc64.h"
#include "lzmasdk/LzmaDec.h"
#include "lzmasdk/Sha256.h"
#include "log.hpp"

namespace {

constexpr size_t kPageSize = 4096;
constexpr size_t kHeaderV3Size = 1580;
constexpr size_t kHeaderV4Size = 1584;
constexpr size_t kCpioHeaderSize = 110;
constexpr size_t kAvbFooterSize = 64;
constexpr uint32_t kCpioRegular = 0100000;
constexpr size_t kMaxExpandedSize = 512ULL * 1024 * 1024;
constexpr unsigned char kBootMagic[] = "ANDROID!";
constexpr unsigned char kGzipMagic[] = {0x1f, 0x8b};
constexpr unsigned char kXzMagic[] = {0xfd, '7', 'z', 'X', 'Z'};
constexpr unsigned char kLz4LegacyMagic[] = {0x02, 0x21, 0x4c, 0x18};
constexpr unsigned char kLz4FrameMagic[] = {0x04, 0x22, 0x4d, 0x18};

struct CpioEntry {
	uint32_t mode = 0;
	uint32_t uid = 0;
	uint32_t gid = 0;
	uint32_t rdev_major = 0;
	uint32_t rdev_minor = 0;
	std::vector<uint8_t> data;
};

using CpioEntries = std::map<std::string, CpioEntry>;

bool fail(std::string *error, const std::string &message)
{
	if (error)
		*error = message;
	return false;
}

bool range_ok(size_t offset, size_t length, size_t size)
{
	return offset <= size && length <= size - offset;
}

size_t align_to(size_t value, size_t alignment)
{
	if (!alignment || value > SIZE_MAX - (alignment - 1))
		return SIZE_MAX;
	return (value + alignment - 1) / alignment * alignment;
}

uint32_t read_le32(const uint8_t *p)
{
	return static_cast<uint32_t>(p[0]) | (static_cast<uint32_t>(p[1]) << 8) |
	       (static_cast<uint32_t>(p[2]) << 16) | (static_cast<uint32_t>(p[3]) << 24);
}

uint64_t read_le64(const uint8_t *p)
{
	return static_cast<uint64_t>(read_le32(p)) |
	       (static_cast<uint64_t>(read_le32(p + 4)) << 32);
}

uint64_t read_be64(const uint8_t *p)
{
	uint64_t value = 0;
	for (size_t i = 0; i < 8; ++i)
		value = (value << 8) | p[i];
	return value;
}

void write_le32(uint8_t *p, uint32_t value)
{
	for (unsigned i = 0; i < 4; ++i)
		p[i] = static_cast<uint8_t>(value >> (i * 8));
}

void write_be64(uint8_t *p, uint64_t value)
{
	for (int i = 7; i >= 0; --i) {
		p[i] = static_cast<uint8_t>(value);
		value >>= 8;
	}
}

std::string normalize_path(const std::string &path)
{
	std::string out;
	size_t start = 0;
	while (start < path.size()) {
		while (start < path.size() && path[start] == '/')
			++start;
		size_t end = start;
		while (end < path.size() && path[end] != '/')
			++end;
		if (end > start && path.compare(start, end - start, ".") != 0) {
			if (!out.empty())
				out.push_back('/');
			out.append(path, start, end - start);
		}
		start = end;
	}
	return out;
}

bool parse_hex(const uint8_t *data, size_t size, uint32_t *value)
{
	uint32_t result = 0;
	for (size_t i = 0; i < size; ++i) {
		const uint8_t c = data[i];
		uint32_t digit;
		if (c >= '0' && c <= '9')
			digit = c - '0';
		else if (c >= 'a' && c <= 'f')
			digit = c - 'a' + 10;
		else if (c >= 'A' && c <= 'F')
			digit = c - 'A' + 10;
		else
			return false;
		result = (result << 4) | digit;
	}
	*value = result;
	return true;
}

bool parse_cpio(const std::vector<uint8_t> &data, CpioEntries *entries, std::string *error)
{
	size_t pos = 0;
	while (range_ok(pos, kCpioHeaderSize, data.size())) {
		const uint8_t *header = data.data() + pos;
		if (std::memcmp(header, "070701", 6) != 0 &&
		    std::memcmp(header, "070702", 6) != 0)
			return fail(error, "unsupported cpio header at offset " + std::to_string(pos));

		uint32_t mode, uid, gid, file_size, rdev_major, rdev_minor, name_size;
		if (!parse_hex(header + 14, 8, &mode) || !parse_hex(header + 22, 8, &uid) ||
		    !parse_hex(header + 30, 8, &gid) || !parse_hex(header + 54, 8, &file_size) ||
		    !parse_hex(header + 78, 8, &rdev_major) ||
		    !parse_hex(header + 86, 8, &rdev_minor) ||
		    !parse_hex(header + 94, 8, &name_size))
			return fail(error, "invalid cpio hex field");
		if (name_size == 0)
			return fail(error, "empty cpio entry name");
		const size_t name_start = pos + kCpioHeaderSize;
		if (!range_ok(name_start, name_size, data.size()))
			return fail(error, "truncated cpio entry name");
		const uint8_t *name_bytes = data.data() + name_start;
		size_t name_length = name_size;
		if (name_bytes[name_length - 1] == 0)
			--name_length;
		std::string name(reinterpret_cast<const char *>(name_bytes), name_length);
		const size_t body_start = align_to(name_start + name_size, 4);
		if (body_start == SIZE_MAX)
			return fail(error, "cpio entry name overflows");

		if (name == "TRAILER!!!") {
			const auto begin = data.begin() + std::min(body_start, data.size());
			const auto magic = std::search(begin, data.end(), std::begin("070701"),
						       std::end("070701") - 1);
			const auto crc_magic = std::search(begin, data.end(), std::begin("070702"),
							   std::end("070702") - 1);
			if (magic == data.end() && crc_magic == data.end())
				break;
			size_t next = data.size();
			if (magic != data.end())
				next = static_cast<size_t>(magic - data.begin());
			if (crc_magic != data.end())
				next = std::min(next, static_cast<size_t>(crc_magic - data.begin()));
			pos = next;
			continue;
		}

		if (!range_ok(body_start, file_size, data.size()))
			return fail(error, "truncated cpio entry data");
		const size_t body_end = body_start + file_size;
		pos = align_to(body_end, 4);
		if (pos == SIZE_MAX)
			return fail(error, "cpio entry data overflows");
		if (name != "." && name != "..") {
			CpioEntry entry{mode, uid, gid, rdev_major, rdev_minor, {}};
			if (file_size)
				entry.data.assign(data.begin() + body_start, data.begin() + body_end);
			(*entries)[normalize_path(name)] = std::move(entry);
		}
	}
	return true;
}

void append_hex(std::vector<uint8_t> *out, uint32_t value)
{
	char field[9];
	std::snprintf(field, sizeof(field), "%08x", value);
	out->insert(out->end(), field, field + 8);
}

void write_cpio_entry(std::vector<uint8_t> *out, uint32_t inode, const std::string &name,
		      const CpioEntry &entry)
{
	out->insert(out->end(), {'0', '7', '0', '7', '0', '1'});
	append_hex(out, inode);
	append_hex(out, entry.mode);
	append_hex(out, entry.uid);
	append_hex(out, entry.gid);
	append_hex(out, 1);
	append_hex(out, 0);
	append_hex(out, static_cast<uint32_t>(entry.data.size()));
	append_hex(out, 0);
	append_hex(out, 0);
	append_hex(out, entry.rdev_major);
	append_hex(out, entry.rdev_minor);
	append_hex(out, static_cast<uint32_t>(name.size() + 1));
	append_hex(out, 0);
	out->insert(out->end(), name.begin(), name.end());
	out->push_back(0);
	while (out->size() % 4)
		out->push_back(0);
	out->insert(out->end(), entry.data.begin(), entry.data.end());
	while (out->size() % 4)
		out->push_back(0);
}

std::vector<uint8_t> dump_cpio(const CpioEntries &entries)
{
	std::vector<uint8_t> out;
	uint32_t inode = 300000;
	for (const auto &item : entries)
		write_cpio_entry(&out, inode++, item.first, item.second);
	write_cpio_entry(&out, inode, "TRAILER!!!", CpioEntry{});
	return out;
}

uint32_t rotl32(uint32_t value, unsigned count)
{
	return (value << count) | (value >> (32 - count));
}

uint32_t xxh32(const uint8_t *data, size_t size, uint32_t seed = 0)
{
	constexpr uint32_t p1 = 0x9e3779b1U, p2 = 0x85ebca77U, p3 = 0xc2b2ae3dU;
	constexpr uint32_t p4 = 0x27d4eb2fU, p5 = 0x165667b1U;
	static constexpr uint8_t empty = 0;
	const uint8_t *p = data ? data : &empty;
	const uint8_t *end = data + size;
	uint32_t hash;
	if (size >= 16) {
		uint32_t v1 = seed + p1 + p2;
		uint32_t v2 = seed + p2;
		uint32_t v3 = seed;
		uint32_t v4 = seed - p1;
		const uint8_t *limit = end - 16;
		do {
			v1 = rotl32(v1 + read_le32(p) * p2, 13) * p1;
			v2 = rotl32(v2 + read_le32(p + 4) * p2, 13) * p1;
			v3 = rotl32(v3 + read_le32(p + 8) * p2, 13) * p1;
			v4 = rotl32(v4 + read_le32(p + 12) * p2, 13) * p1;
			p += 16;
		} while (p <= limit);
		hash = rotl32(v1, 1) + rotl32(v2, 7) + rotl32(v3, 12) + rotl32(v4, 18);
	} else {
		hash = seed + p5;
	}
	hash += static_cast<uint32_t>(size);
	while (static_cast<size_t>(end - p) >= 4) {
		hash = rotl32(hash + read_le32(p) * p3, 17) * p4;
		p += 4;
	}
	while (p < end) {
		hash = rotl32(hash + *p++ * p5, 11) * p1;
	}
	hash ^= hash >> 15;
	hash *= p2;
	hash ^= hash >> 13;
	hash *= p3;
	hash ^= hash >> 16;
	return hash;
}

bool lz4_decode_block(const uint8_t *input, size_t input_size, std::vector<uint8_t> *output,
		      size_t max_output, std::string *error)
{
	size_t pos = 0;
	while (pos < input_size) {
		const uint8_t token = input[pos++];
		size_t literal_size = token >> 4;
		if (literal_size == 15) {
			uint8_t extension;
			do {
				if (pos >= input_size)
					return fail(error, "truncated LZ4 literal length");
				extension = input[pos++];
				if (literal_size > SIZE_MAX - extension)
					return fail(error, "LZ4 literal length overflows");
				literal_size += extension;
			} while (extension == 255);
		}
		if (!range_ok(pos, literal_size, input_size) ||
		    literal_size > max_output - std::min(max_output, output->size()))
			return fail(error, "invalid LZ4 literal range");
		output->insert(output->end(), input + pos, input + pos + literal_size);
		pos += literal_size;
		if (pos == input_size)
			return true;
		if (!range_ok(pos, 2, input_size))
			return fail(error, "truncated LZ4 match offset");
		const size_t offset = static_cast<size_t>(input[pos]) |
				      (static_cast<size_t>(input[pos + 1]) << 8);
		pos += 2;
		if (offset == 0 || offset > output->size())
			return fail(error, "invalid LZ4 match offset");
		size_t match_size = (token & 0x0f) + 4;
		if ((token & 0x0f) == 15) {
			uint8_t extension;
			do {
				if (pos >= input_size)
					return fail(error, "truncated LZ4 match length");
				extension = input[pos++];
				if (match_size > SIZE_MAX - extension)
					return fail(error, "LZ4 match length overflows");
				match_size += extension;
			} while (extension == 255);
		}
		if (match_size > max_output - std::min(max_output, output->size()))
			return fail(error, "expanded LZ4 block is too large");
		for (size_t i = 0; i < match_size; ++i)
			output->push_back((*output)[output->size() - offset]);
	}
	return true;
}

enum class RamdiskFormat { Raw, Gzip, Lz4Legacy, Lz4Lg, Lz4Frame };

constexpr size_t kLegacyBlockSize = 8 * 1024 * 1024;

bool decompress_lz4_legacy(const std::vector<uint8_t> &input, std::vector<uint8_t> *output,
			   RamdiskFormat *format, std::string *error)
{
	*format = RamdiskFormat::Lz4Legacy;
	size_t pos = sizeof(kLz4LegacyMagic);
	while (range_ok(pos, 4, input.size())) {
		const uint32_t compressed_size = read_le32(input.data() + pos);
		pos += 4;
		if (pos == input.size() && compressed_size == output->size()) {
			*format = RamdiskFormat::Lz4Lg;
			return true;
		}
		if (!compressed_size || !range_ok(pos, compressed_size, input.size()))
			return fail(error, "invalid legacy LZ4 block length");
		const size_t before = output->size();
		if (!lz4_decode_block(input.data() + pos, compressed_size, output, kMaxExpandedSize,
				      error))
			return false;
		if (output->size() - before > kLegacyBlockSize)
			return fail(error, "legacy LZ4 block exceeds 8 MiB");
		pos += compressed_size;
	}
	return pos == input.size() || fail(error, "truncated legacy LZ4 block header");
}

bool decompress_lz4_frame(const std::vector<uint8_t> &input, std::vector<uint8_t> *output,
			  std::string *error)
{
	if (input.size() < 7)
		return fail(error, "truncated LZ4 frame");
	size_t pos = 4;
	const size_t descriptor_start = pos;
	const uint8_t flags = input[pos++];
	const uint8_t block_descriptor = input[pos++];
	if ((flags >> 6) != 1)
		return fail(error, "unsupported LZ4 frame version");
	if (flags & 0x02)
		return fail(error, "invalid LZ4 frame flags");
	const uint8_t max_block_code = (block_descriptor >> 4) & 0x07;
	const size_t max_block_size = max_block_code == 4 ? 64 * 1024
				      : max_block_code == 5 ? 256 * 1024
				      : max_block_code == 6 ? 1024 * 1024
				      : max_block_code == 7 ? 4 * 1024 * 1024
							    : 0;
	if (!max_block_size || (block_descriptor & 0x8f) != 0)
		return fail(error, "invalid LZ4 frame block descriptor");
	const bool block_checksum = flags & 0x10;
	const bool content_size_present = flags & 0x08;
	const bool content_checksum = flags & 0x04;
	uint64_t content_size = UINT64_MAX;
	if (content_size_present) {
		if (!range_ok(pos, 8, input.size()))
			return fail(error, "truncated LZ4 content size");
		content_size = read_le64(input.data() + pos);
		pos += 8;
	}
	if (flags & 0x01) {
		return fail(error, "LZ4 frames requiring a dictionary are not supported");
	}
	if (pos >= input.size())
		return fail(error, "truncated LZ4 frame header checksum");
	const size_t descriptor_size = pos - descriptor_start;
	const uint8_t header_checksum = input[pos++];
	if (header_checksum != static_cast<uint8_t>(
				       xxh32(input.data() + descriptor_start, descriptor_size) >> 8))
		return fail(error, "invalid LZ4 frame header checksum");
	bool has_end_mark = false;
	while (range_ok(pos, 4, input.size())) {
		const uint32_t block_word = read_le32(input.data() + pos);
		pos += 4;
		if (!block_word) {
			has_end_mark = true;
			break;
		}
		const bool uncompressed = block_word & 0x80000000U;
		const size_t block_size = block_word & 0x7fffffffU;
		if (block_size > max_block_size || !range_ok(pos, block_size, input.size()))
			return fail(error, "truncated LZ4 frame block");
		if (uncompressed) {
			if (block_size > kMaxExpandedSize - std::min(kMaxExpandedSize, output->size()))
				return fail(error, "expanded LZ4 frame is too large");
			output->insert(output->end(), input.begin() + pos, input.begin() + pos + block_size);
		} else {
			if (!lz4_decode_block(input.data() + pos, block_size, output, kMaxExpandedSize,
					      error))
				return false;
		}
		if (block_checksum) {
			if (!range_ok(pos + block_size, 4, input.size()))
				return fail(error, "truncated LZ4 block checksum");
			if (read_le32(input.data() + pos + block_size) !=
			    xxh32(input.data() + pos, block_size))
				return fail(error, "invalid LZ4 block checksum");
			pos += 4;
		}
		pos += block_size;
	}
	if (!has_end_mark)
		return fail(error, "LZ4 frame is missing its end marker");
	if (content_size != UINT64_MAX && output->size() != content_size)
		return fail(error, "LZ4 frame content size mismatch");
	if (content_checksum) {
		if (!range_ok(pos, 4, input.size()))
			return fail(error, "truncated LZ4 content checksum");
		const uint32_t expected = read_le32(input.data() + pos);
		const uint32_t actual = xxh32(output->data(), output->size());
		if (expected != actual)
			return fail(error, "invalid LZ4 content checksum (expected " +
						std::to_string(expected) + ", got " +
						std::to_string(actual) + ")");
	}
	(void)flags;
	return true;
}

bool decompress_gzip(const std::vector<uint8_t> &input, std::vector<uint8_t> *output,
		     std::string *error)
{
	if (input.size() > UINT_MAX)
		return fail(error, "gzip ramdisk exceeds decoder input limit");
	z_stream stream{};
	if (inflateInit2(&stream, 15 + 16) != Z_OK)
		return fail(error, "cannot initialize gzip decoder");
	stream.next_in = const_cast<Bytef *>(input.data());
	stream.avail_in = static_cast<uInt>(input.size());
	std::array<uint8_t, 64 * 1024> buffer{};
	for (;;) {
		int result = Z_OK;
		do {
			stream.next_out = buffer.data();
			stream.avail_out = buffer.size();
			result = inflate(&stream, Z_NO_FLUSH);
			const size_t produced = buffer.size() - stream.avail_out;
			if (produced > kMaxExpandedSize - std::min(kMaxExpandedSize, output->size())) {
				inflateEnd(&stream);
				return fail(error, "expanded gzip ramdisk is too large");
			}
			output->insert(output->end(), buffer.begin(), buffer.begin() + produced);
		} while (result == Z_OK);
		if (result != Z_STREAM_END) {
			inflateEnd(&stream);
			return fail(error, "failed to decompress gzip ramdisk");
		}
		if (stream.avail_in == 0) {
			inflateEnd(&stream);
			return true;
		}
		Bytef *next_input = stream.next_in;
		const uInt remaining_input = stream.avail_in;
		if (inflateReset2(&stream, 15 + 16) != Z_OK) {
			inflateEnd(&stream);
			return fail(error, "cannot reset gzip decoder");
		}
		stream.next_in = next_input;
		stream.avail_in = remaining_input;
	}
}

bool decompress_xz(const std::vector<uint8_t> &input, std::vector<uint8_t> *output,
		   std::string *error)
{
	static std::once_flag codec_tables_once;
	std::call_once(codec_tables_once, [] {
		CrcGenerateTable();
		Crc64GenerateTable();
		Sha256Prepare();
	});
	for (size_t capacity = 1024 * 1024; capacity <= kMaxExpandedSize; capacity *= 2) {
		output->assign(capacity, 0);
		CXzUnpacker unpacker{};
		XzUnpacker_Construct(&unpacker, &g_Alloc);
		XzUnpacker_Init(&unpacker);
		SizeT dst_size = capacity;
		SizeT src_size = input.size();
		ECoderStatus status = CODER_STATUS_NOT_SPECIFIED;
		const SRes result = XzUnpacker_CodeFull(&unpacker, output->data(), &dst_size,
							input.data(), &src_size, CODER_FINISH_END,
							&status);
		const bool finished = XzUnpacker_IsStreamWasFinished(&unpacker) != 0;
		XzUnpacker_Free(&unpacker);
		if (result == SZ_OK && finished) {
			output->resize(dst_size);
			return true;
		}
		if (result != SZ_OK || dst_size < capacity)
			return fail(error, "failed to decompress XZ ramdisk");
		if (capacity > kMaxExpandedSize / 2)
			break;
	}
	return fail(error, "expanded XZ ramdisk exceeds size limit");
}

bool decompress_lzma(const std::vector<uint8_t> &input, std::vector<uint8_t> *output,
		     std::string *error)
{
	if (input.size() < 13)
		return fail(error, "truncated LZMA ramdisk");
	const uint64_t advertised_size = read_le64(input.data() + 5);
	const bool unknown_size = advertised_size == UINT64_MAX;
	if (!unknown_size && advertised_size > kMaxExpandedSize)
		return fail(error, "expanded LZMA ramdisk exceeds size limit");
	size_t capacity = unknown_size ? 1024 * 1024 : static_cast<size_t>(advertised_size);
	for (;;) {
		output->assign(std::max<size_t>(capacity, 1), 0);
		SizeT dst_size = capacity;
		SizeT src_size = input.size() - 13;
		ELzmaStatus status = LZMA_STATUS_NOT_SPECIFIED;
		const SRes result =
			LzmaDecode(output->data(), &dst_size, input.data() + 13, &src_size,
				   input.data(), 5,
				   unknown_size ? LZMA_FINISH_END : LZMA_FINISH_ANY, &status,
				   &g_Alloc);
		if (result == SZ_OK &&
		    ((!unknown_size && dst_size == advertised_size) ||
		     (unknown_size && status == LZMA_STATUS_FINISHED_WITH_MARK))) {
			output->resize(dst_size);
			return true;
		}
		if (!unknown_size || result != SZ_OK || dst_size < capacity ||
		    capacity > kMaxExpandedSize / 2)
			return fail(error, "failed to decompress LZMA ramdisk");
		capacity *= 2;
	}
}

bool decompress_ramdisk(const std::vector<uint8_t> &input, std::vector<uint8_t> *output,
			RamdiskFormat *format, std::string *error)
{
	*format = RamdiskFormat::Raw;
	if (input.size() >= sizeof(kGzipMagic) &&
	    std::memcmp(input.data(), kGzipMagic, sizeof(kGzipMagic)) == 0) {
		*format = RamdiskFormat::Gzip;
		return decompress_gzip(input, output, error);
	}
	if (input.size() >= sizeof(kXzMagic) &&
	    std::memcmp(input.data(), kXzMagic, sizeof(kXzMagic)) == 0)
		return decompress_xz(input, output, error);
	if (input.size() >= sizeof(kLz4LegacyMagic) &&
	    std::memcmp(input.data(), kLz4LegacyMagic, sizeof(kLz4LegacyMagic)) == 0)
		return decompress_lz4_legacy(input, output, format, error);
	if (input.size() >= sizeof(kLz4FrameMagic) &&
	    std::memcmp(input.data(), kLz4FrameMagic, sizeof(kLz4FrameMagic)) == 0) {
		*format = RamdiskFormat::Lz4Frame;
		return decompress_lz4_frame(input, output, error);
	}
	if (input.size() >= 3 && std::memcmp(input.data(), "BZh", 3) == 0)
		return fail(error, "bzip2 ramdisks are not supported");
	if (input.size() >= 4 && std::memcmp(input.data(), "\x89LZO", 4) == 0)
		return fail(error, "LZOP ramdisks are not supported");
	if (input.size() > 13 && input[0] == 0x5d) {
		const uint32_t dictionary_size = read_le32(input.data() + 1);
		if (dictionary_size && (dictionary_size & (dictionary_size - 1)) == 0 &&
		    read_le64(input.data() + 5) == UINT64_MAX)
			return decompress_lzma(input, output, error);
	}
	*output = input;
	return true;
}

bool compress_lz4(const std::vector<uint8_t> &input, RamdiskFormat format,
		  std::vector<uint8_t> *output, std::string *error)
{
	const bool frame = format == RamdiskFormat::Lz4Frame;
	const size_t block_size = frame ? 4 * 1024 * 1024 : kLegacyBlockSize;
	if (frame) {
		// Independent 4 MiB blocks, without optional checksums or dictionary.
		output->assign(std::begin(kLz4FrameMagic), std::end(kLz4FrameMagic));
		output->insert(output->end(), {0x60, 0x70});
		output->push_back(static_cast<uint8_t>(xxh32(output->data() + 4, 2) >> 8));
	} else {
		output->assign(std::begin(kLz4LegacyMagic), std::end(kLz4LegacyMagic));
	}
	for (size_t pos = 0; pos < input.size(); pos += block_size) {
		const int size = static_cast<int>(std::min(block_size, input.size() - pos));
		const int capacity = LZ4_compressBound(size);
		const size_t start = output->size();
		output->resize(start + 4 + capacity);
		auto *block = output->data() + start + 4;
		const int written = LZ4_compress_default(
			reinterpret_cast<const char *>(input.data() + pos),
			reinterpret_cast<char *>(block), size, capacity);
		if (!written)
			return fail(error, "failed to compress LZ4 ramdisk");
		if (frame && written >= size) {
			write_le32(output->data() + start, 0x80000000U | size);
			std::memcpy(block, input.data() + pos, size);
			output->resize(start + 4 + size);
		} else {
			write_le32(output->data() + start, written);
			output->resize(start + 4 + written);
		}
	}
	if (frame || format == RamdiskFormat::Lz4Lg) {
		const size_t end = output->size();
		output->resize(end + 4);
		write_le32(output->data() + end, frame ? 0 : static_cast<uint32_t>(input.size()));
	}
	return true;
}

bool compress_gzip(const std::vector<uint8_t> &input, std::vector<uint8_t> *output,
		   std::string *error)
{
	z_stream stream{};
	if (deflateInit2(&stream, Z_DEFAULT_COMPRESSION, Z_DEFLATED, 15 + 16, 8,
			 Z_DEFAULT_STRATEGY) != Z_OK)
		return fail(error, "cannot initialize gzip encoder");
	std::array<uint8_t, 64 * 1024> buffer{};
	size_t input_pos = 0;
	int result = Z_OK;
	do {
		const size_t chunk = std::min(input.size() - input_pos,
					      static_cast<size_t>(UINT_MAX));
		stream.next_in = const_cast<Bytef *>(input.data() + input_pos);
		stream.avail_in = static_cast<uInt>(chunk);
		input_pos += chunk;
		const int flush = input_pos == input.size() ? Z_FINISH : Z_NO_FLUSH;
		do {
			stream.next_out = buffer.data();
			stream.avail_out = buffer.size();
			result = deflate(&stream, flush);
			const size_t produced = buffer.size() - stream.avail_out;
			output->insert(output->end(), buffer.begin(), buffer.begin() + produced);
		} while (stream.avail_out == 0);
	} while (result != Z_STREAM_END);
	deflateEnd(&stream);
	if (result != Z_STREAM_END)
		return fail(error, "failed to compress gzip ramdisk");
	return true;
}

bool read_file(const char *path, std::vector<uint8_t> *data, std::string *error)
{
	const int fd = open(path, O_RDONLY | O_CLOEXEC);
	if (fd < 0)
		return fail(error, "read " + std::string(path) + ": " + std::strerror(errno));
	std::array<uint8_t, 64 * 1024> buffer{};
	for (;;) {
		const ssize_t count = read(fd, buffer.data(), buffer.size());
		if (count < 0 && errno == EINTR)
			continue;
		if (count < 0) {
			const std::string message = "read " + std::string(path) + ": " +
						    std::strerror(errno);
			close(fd);
			return fail(error, message);
		}
		if (count == 0)
			break;
		data->insert(data->end(), buffer.begin(), buffer.begin() + count);
	}
	close(fd);
	return true;
}

bool make_parent_directories(const char *path, std::string *error)
{
	std::string parent(path);
	const size_t slash = parent.find_last_of('/');
	if (slash == std::string::npos)
		return true;
	parent.resize(slash);
	if (parent.empty())
		return true;
	for (size_t i = 1; i < parent.size(); ++i) {
		if (parent[i] != '/')
			continue;
		const std::string part = parent.substr(0, i);
		if (!part.empty() && mkdir(part.c_str(), 0755) < 0 && errno != EEXIST)
			return fail(error, "create " + part + ": " + std::strerror(errno));
	}
	if (mkdir(parent.c_str(), 0755) < 0 && errno != EEXIST)
		return fail(error, "create " + parent + ": " + std::strerror(errno));
	return true;
}

bool write_file(const char *path, const std::vector<uint8_t> &data, std::string *error)
{
	if (!make_parent_directories(path, error))
		return false;
	const int fd = open(path, O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0644);
	if (fd < 0)
		return fail(error, "write " + std::string(path) + ": " + std::strerror(errno));
	size_t offset = 0;
	while (offset < data.size()) {
		const ssize_t count = write(fd, data.data() + offset, data.size() - offset);
		if (count < 0 && errno == EINTR)
			continue;
		if (count <= 0) {
			const std::string message = "write " + std::string(path) + ": " +
						    std::strerror(errno);
			close(fd);
			return fail(error, message);
		}
		offset += static_cast<size_t>(count);
	}
	if (close(fd) < 0)
		return fail(error, "close " + std::string(path) + ": " + std::strerror(errno));
	return true;
}

bool patch_image(std::vector<uint8_t> *image, const std::vector<uint8_t> &new_ramdisk,
		 std::string *error)
{
	if (image->size() < kHeaderV3Size ||
	    std::memcmp(image->data(), kBootMagic, sizeof(kBootMagic) - 1) != 0)
		return fail(error, "not a boot image or truncated header");
	const uint32_t version = read_le32(image->data() + 40);
	if (version != 3 && version != 4)
		return fail(error, "only init_boot v3/v4 images are supported (got " +
				    std::to_string(version) + ")");
	const size_t header_size = version == 3 ? kHeaderV3Size : kHeaderV4Size;
	if (image->size() < header_size)
		return fail(error, "truncated boot header");
	const uint32_t kernel_size = read_le32(image->data() + 8);
	const uint32_t old_ramdisk_size = read_le32(image->data() + 12);
	const uint32_t signature_size = version == 4 ? read_le32(image->data() + 1580) : 0;
	size_t block_start = kPageSize;
	const size_t kernel_start = block_start;
	if (!range_ok(kernel_start, kernel_size, image->size()))
		return fail(error, "truncated kernel block");
	block_start = align_to(kernel_start + kernel_size, kPageSize);
	const size_t ramdisk_start = block_start;
	if (!range_ok(ramdisk_start, old_ramdisk_size, image->size()))
		return fail(error, "truncated ramdisk block");
	block_start = align_to(ramdisk_start + old_ramdisk_size, kPageSize);
	const size_t signature_start = block_start;
	if (signature_size && !range_ok(signature_start, signature_size, image->size()))
		return fail(error, "truncated signature block");
	const size_t blocks_end = align_to(signature_start + signature_size, kPageSize);

	std::vector<uint8_t> output;
	output.reserve(image->size() + new_ramdisk.size());
	output.insert(output.end(), image->begin(), image->begin() + kPageSize);
	output.insert(output.end(), image->begin() + kernel_start,
		      image->begin() + kernel_start + kernel_size);
	output.resize(align_to(output.size(), kPageSize), 0);
	output.insert(output.end(), new_ramdisk.begin(), new_ramdisk.end());
	const size_t new_ramdisk_size = new_ramdisk.size();
	output.resize(align_to(output.size(), kPageSize), 0);
	if (signature_size) {
		output.insert(output.end(), image->begin() + signature_start,
			      image->begin() + signature_start + signature_size);
		output.resize(align_to(output.size(), kPageSize), 0);
	}
	if (new_ramdisk_size > UINT32_MAX)
		return fail(error, "patched ramdisk is too large");
	write_le32(output.data() + 12, static_cast<uint32_t>(new_ramdisk_size));

	if (image->size() >= kAvbFooterSize) {
		const size_t footer_start = image->size() - kAvbFooterSize;
		const uint8_t *footer = image->data() + footer_start;
		if (std::memcmp(footer, "AVBf", 4) == 0) {
			const uint64_t original_image_size = read_be64(footer + 12);
			const uint64_t vbmeta_offset = read_be64(footer + 20);
			const uint64_t vbmeta_size = read_be64(footer + 28);
			if (original_image_size <= image->size() && vbmeta_offset <= image->size() &&
			    vbmeta_size <= image->size() - vbmeta_offset &&
			    vbmeta_size >= 4 &&
			    std::memcmp(image->data() + vbmeta_offset, "AVB0", 4) == 0) {
				if (original_image_size > blocks_end &&
				    original_image_size <= image->size()) {
					output.insert(output.end(), image->begin() + blocks_end,
						      image->begin() + original_image_size);
					output.resize(align_to(output.size(), kPageSize), 0);
				}
				const uint64_t new_original_size = output.size();
				output.resize(align_to(output.size(), 4096), 0);
				const uint64_t new_vbmeta_offset = output.size();
				output.insert(output.end(), image->begin() + vbmeta_offset,
					      image->begin() + vbmeta_offset + vbmeta_size);
				const size_t zero_end = image->size() - kAvbFooterSize;
				if (output.size() > zero_end)
					return fail(error, "AVB footer would overlap the patched image");
				output.resize(zero_end, 0);
				std::array<uint8_t, kAvbFooterSize> new_footer{};
				std::copy(footer, footer + kAvbFooterSize, new_footer.begin());
				write_be64(new_footer.data() + 12, new_original_size);
				write_be64(new_footer.data() + 20, new_vbmeta_offset);
				output.insert(output.end(), new_footer.begin(), new_footer.end());
			}
		}
	}
	*image = std::move(output);
	return true;
}

bool read_path(const char *path, const char *name, std::string *error)
{
	if (!path)
		return fail(error, std::string(name) + ": null path");
	if (!*path)
		return fail(error, std::string(name) + ": empty path");
	return true;
}

bool patch_init_boot_impl(const char *image_path, const char *module_path, const char *init_path,
			  const char *output_path, std::string *error)
{
	if (!read_path(image_path, "image", error) || !read_path(module_path, "module", error) ||
	    !read_path(init_path, "init", error) || !read_path(output_path, "output", error))
		return false;

	std::vector<uint8_t> module_data, init_data, image_data;
	if (!read_file(module_path, &module_data, error) ||
	    !read_file(init_path, &init_data, error) ||
	    !read_file(image_path, &image_data, error))
		return false;
	if (image_data.size() < kHeaderV3Size)
		return fail(error, "parse " + std::string(image_path) + ": truncated boot header");
	const uint32_t version = read_le32(image_data.data() + 40);
	if (version != 3 && version != 4)
		return fail(error, "only init_boot v3/v4 images are supported (got " +
				    std::to_string(version) + ")");

	const uint32_t kernel_size = read_le32(image_data.data() + 8);
	const uint32_t ramdisk_size = read_le32(image_data.data() + 12);
	const size_t ramdisk_start = align_to(kPageSize + static_cast<size_t>(kernel_size),
					      kPageSize);
	if (ramdisk_start == SIZE_MAX || !range_ok(ramdisk_start, ramdisk_size, image_data.size()))
		return fail(error, "parse " + std::string(image_path) + ": truncated ramdisk block");
	std::vector<uint8_t> raw_ramdisk(image_data.begin() + ramdisk_start,
					 image_data.begin() + ramdisk_start + ramdisk_size);
	std::vector<uint8_t> decompressed;
	RamdiskFormat format;
	if (!decompress_ramdisk(raw_ramdisk, &decompressed, &format, error))
		return false;

	CpioEntries entries;
	if (!parse_cpio(decompressed, &entries, error))
		return fail(error, "failed to parse ramdisk: " + *error);
	const auto original = entries.find("init");
	if (entries.find("init.real") == entries.end()) {
		if (original == entries.end())
			return fail(error, "init_boot ramdisk has no /init");
		entries["init.real"] = original->second;
	}
	entries["init"] = CpioEntry{kCpioRegular | 0755, 0, 0, 0, 0, std::move(init_data)};
	entries["nksu.ko"] = CpioEntry{kCpioRegular | 0644, 0, 0, 0, 0, std::move(module_data)};
	entries["nksu.preinit"] =
		CpioEntry{kCpioRegular | 0644, 0, 0, 0, 0, {'1', '\n'}};
	std::vector<uint8_t> packed = dump_cpio(entries);
	std::vector<uint8_t> encoded;
	if (format == RamdiskFormat::Gzip) {
		if (!compress_gzip(packed, &encoded, error))
			return false;
	} else if (format == RamdiskFormat::Raw) {
		encoded = std::move(packed);
	} else if (!compress_lz4(packed, format, &encoded, error)) {
		return false;
	}
	if (!patch_image(&image_data, encoded, error))
		return false;
	return write_file(output_path, image_data, error);
}

} // namespace

namespace nc {

void patch_init_boot(const std::string &image_path, const std::string &module_path,
		     const std::string &init_path, const std::string &output_path)
{
	LOGI("patch init_boot: image=%s module=%s init=%s out=%s", image_path.c_str(),
	     module_path.c_str(), init_path.c_str(), output_path.c_str());

	std::string error;
	if (patch_init_boot_impl(image_path.c_str(), module_path.c_str(), init_path.c_str(),
				 output_path.c_str(), &error)) {
		LOGI("patch init_boot: success");
		return;
	}
	if (error.empty())
		error = "patch init_boot failed";
	LOGE("patch init_boot failed: %s", error.c_str());
	throw std::runtime_error(error);
}

} // namespace nc
