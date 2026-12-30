// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Bounded reader for Android Binary XML (ABX).
 *
 * This deliberately implements only the ABX wire format needed to locate a
 * direct-child <package>, its <sigs>/<cert key="..."> value, and manager
 * identity attributes. It validates the complete document before returning a
 * match: partially written or malformed packages.xml must never authorize a
 * UID.
 */

#include <linux/errno.h>
#include <linux/slab.h>
#include <linux/string.h>
#include <linux/types.h>

#include "manager/abx.h"

#define ABX_TOKEN_START_DOCUMENT 0
#define ABX_TOKEN_END_DOCUMENT 1
#define ABX_TOKEN_START_TAG 2
#define ABX_TOKEN_END_TAG 3
#define ABX_TOKEN_TEXT 4
#define ABX_TOKEN_ATTRIBUTE 15

#define ABX_TYPE_NULL 0x10
#define ABX_TYPE_STRING 0x20
#define ABX_TYPE_STRING_INTERNED 0x30
#define ABX_TYPE_BYTES_HEX 0x40
#define ABX_TYPE_BYTES_BASE64 0x50
#define ABX_TYPE_INT 0x60
#define ABX_TYPE_INT_HEX 0x70
#define ABX_TYPE_LONG 0x80
#define ABX_TYPE_LONG_HEX 0x90
#define ABX_TYPE_FLOAT 0xa0
#define ABX_TYPE_DOUBLE 0xb0
#define ABX_TYPE_BOOLEAN_TRUE 0xc0
#define ABX_TYPE_BOOLEAN_FALSE 0xd0

#define ABX_INTERNED_SENTINEL 0xffff
#define ABX_MAX_DEPTH 128
#define ABX_MAX_INTERNED_STRINGS 4096
#define ABX_MAGIC "ABX\0"
#define ABX_MAGIC_LEN 4

struct abx_string {
	const u8 *data;
	u16 len;
};

struct abx_reader {
	const u8 *buf;
	size_t len;
	size_t pos;
	struct abx_string *interned;
	size_t interned_count;
	size_t interned_capacity;
};

struct abx_value {
	u8 type;
	const u8 *data;
	size_t len;
	u64 number;
};

struct abx_element {
	struct abx_string name;
};

struct abx_package_data {
	struct abx_package package;
	const u8 *cert;
	size_t cert_len;
};

static bool abx_has_bytes(const struct abx_reader *r, size_t count)
{
	return r->pos <= r->len && count <= r->len - r->pos;
}

static int abx_read_u8(struct abx_reader *r, u8 *value)
{
	if (!abx_has_bytes(r, 1))
		return -EINVAL;
	*value = r->buf[r->pos++];
	return 0;
}

static int abx_read_u16(struct abx_reader *r, u16 *value)
{
	if (!abx_has_bytes(r, 2))
		return -EINVAL;
	*value = ((u16)r->buf[r->pos] << 8) | r->buf[r->pos + 1];
	r->pos += 2;
	return 0;
}

static int abx_read_u32(struct abx_reader *r, u32 *value)
{
	if (!abx_has_bytes(r, 4))
		return -EINVAL;
	*value = ((u32)r->buf[r->pos] << 24) | ((u32)r->buf[r->pos + 1] << 16) |
		 ((u32)r->buf[r->pos + 2] << 8) | r->buf[r->pos + 3];
	r->pos += 4;
	return 0;
}

static int abx_read_u64(struct abx_reader *r, u64 *value)
{
	int i;

	if (!abx_has_bytes(r, 8))
		return -EINVAL;
	*value = 0;
	for (i = 0; i < 8; i++)
		*value = (*value << 8) | r->buf[r->pos + i];
	r->pos += 8;
	return 0;
}

static int abx_read_string(struct abx_reader *r, struct abx_string *string)
{
	u16 length;

	if (abx_read_u16(r, &length) || !abx_has_bytes(r, length))
		return -EINVAL;
	string->data = r->buf + r->pos;
	string->len = length;
	r->pos += length;
	return 0;
}

static int abx_intern_string(struct abx_reader *r, struct abx_string string)
{
	struct abx_string *new_table;
	size_t capacity;

	if (r->interned_count == ABX_MAX_INTERNED_STRINGS)
		return -E2BIG;

	if (r->interned_count == r->interned_capacity) {
		capacity = r->interned_capacity ? r->interned_capacity * 2 : 32;
		if (capacity > ABX_MAX_INTERNED_STRINGS)
			capacity = ABX_MAX_INTERNED_STRINGS;
		new_table = krealloc(r->interned, capacity * sizeof(*r->interned), GFP_KERNEL);
		if (!new_table)
			return -ENOMEM;
		r->interned = new_table;
		r->interned_capacity = capacity;
	}

	r->interned[r->interned_count++] = string;
	return 0;
}

/* Read an ABX string encoded through writeInternedUTF(). */
static int abx_read_interned(struct abx_reader *r, struct abx_string *string)
{
	u16 reference;
	int ret;

	ret = abx_read_u16(r, &reference);
	if (ret)
		return ret;

	if (reference == ABX_INTERNED_SENTINEL) {
		ret = abx_read_string(r, string);
		if (ret)
			return ret;
		return abx_intern_string(r, *string);
	}

	if (reference >= r->interned_count)
		return -EINVAL;
	*string = r->interned[reference];
	return 0;
}

static bool abx_string_eq(const struct abx_string *string, const char *literal)
{
	size_t length = strlen(literal);

	return string->len == length && !memcmp(string->data, literal, length);
}

static int abx_read_value(struct abx_reader *r, u8 type, struct abx_value *value)
{
	struct abx_string string;
	u16 length;
	u32 word;
	int ret;

	memset(value, 0, sizeof(*value));
	value->type = type;

	switch (type) {
	case ABX_TYPE_NULL:
	case ABX_TYPE_BOOLEAN_TRUE:
	case ABX_TYPE_BOOLEAN_FALSE:
		return 0;
	case ABX_TYPE_STRING:
		ret = abx_read_string(r, &string);
		if (ret)
			return ret;
		value->data = string.data;
		value->len = string.len;
		return 0;
	case ABX_TYPE_STRING_INTERNED: {
		ret = abx_read_interned(r, &string);
		if (ret)
			return ret;
		value->data = string.data;
		value->len = string.len;
		return 0;
	}
	case ABX_TYPE_BYTES_HEX:
	case ABX_TYPE_BYTES_BASE64:
		if (abx_read_u16(r, &length) || !abx_has_bytes(r, length))
			return -EINVAL;
		value->data = r->buf + r->pos;
		value->len = length;
		r->pos += length;
		return 0;
	case ABX_TYPE_INT:
	case ABX_TYPE_INT_HEX:
		ret = abx_read_u32(r, &word);
		if (!ret)
			value->number = word;
		return ret;
	case ABX_TYPE_LONG:
	case ABX_TYPE_LONG_HEX:
	case ABX_TYPE_DOUBLE:
		return abx_read_u64(r, &value->number);
	case ABX_TYPE_FLOAT:
		return abx_read_u32(r, &word);
	default:
		return -EINVAL;
	}
}

static int abx_copy_attr(char *destination, size_t capacity, const struct abx_value *value)
{
	if (value->type == ABX_TYPE_NULL) {
		destination[0] = '\0';
		return 0;
	}
	if (value->type != ABX_TYPE_STRING && value->type != ABX_TYPE_STRING_INTERNED)
		return -EINVAL;
	if (value->len >= capacity || (value->len && memchr(value->data, '\0', value->len)))
		return -ENAMETOOLONG;

	memcpy(destination, value->data, value->len);
	destination[value->len] = '\0';
	return 0;
}

/*
 * Consume the attribute sequence following a start-tag and collect only the
 * fields relevant to this scan. Unknown attributes are still fully decoded,
 * so malformed values cannot desynchronize the stream.
 */
static int abx_read_attributes(struct abx_reader *r, bool is_package, bool is_cert,
			       struct abx_package_data *package)
{
	while (abx_has_bytes(r, 1)) {
		struct abx_string name;
		struct abx_value value;
		size_t saved_pos = r->pos;
		u8 event, type;
		int ret;

		if (abx_read_u8(r, &event))
			return -EINVAL;
		if ((event & 0x0f) != ABX_TOKEN_ATTRIBUTE) {
			r->pos = saved_pos;
			return 0;
		}

		type = event & 0xf0;
		ret = abx_read_interned(r, &name);
		if (ret)
			return ret;
		ret = abx_read_value(r, type, &value);
		if (ret)
			return ret;

		if (is_package && abx_string_eq(&name, "name")) {
			ret = abx_copy_attr(package->package.name, sizeof(package->package.name),
					    &value);
			if (ret)
				return ret;
		} else if (is_package && abx_string_eq(&name, "sharedUserId")) {
			if (type != ABX_TYPE_INT && type != ABX_TYPE_INT_HEX)
				return -EINVAL;
			package->package.uid = (u32)value.number;
			package->package.has_uid = true;
		} else if (is_package && abx_string_eq(&name, "userId")) {
			if (type != ABX_TYPE_INT && type != ABX_TYPE_INT_HEX)
				return -EINVAL;
			if (!package->package.has_uid)
				package->package.uid = (u32)value.number;
			package->package.has_uid = true;
		} else if (is_cert && abx_string_eq(&name, "key")) {
			if (type != ABX_TYPE_BYTES_HEX && type != ABX_TYPE_BYTES_BASE64)
				return -EINVAL;
			package->cert = value.data;
			package->cert_len = value.len;
		}
	}

	return 0;
}

static int abx_read_text(struct abx_reader *r, u8 type)
{
	struct abx_value value;

	/* ABX text-like events carry a typed value, just like attributes. */
	return abx_read_value(r, type, &value);
}

enum abx_result abx_find_package_by_cert(const u8 *buf, size_t len, abx_cert_match match, void *ctx,
					 struct abx_package *out)
{
	struct abx_reader reader = {
		.buf = buf,
		.len = len,
		.pos = ABX_MAGIC_LEN,
	};
	struct abx_element *stack;
	struct abx_package_data current_package = {};
	struct abx_package matched_package = {};
	size_t depth = 0;
	size_t package_depth = 0;
	size_t sigs_depth = 0;
	bool started = false;
	bool root_seen = false;
	bool root_closed = false;
	bool package_cert_seen = false;
	bool found = false;
	bool complete = false;

	if (!out)
		return ABX_PARSE_ERROR;
	memset(out, 0, sizeof(*out));
	if (!buf || !match || len < ABX_MAGIC_LEN || memcmp(buf, ABX_MAGIC, ABX_MAGIC_LEN))
		return ABX_PARSE_ERROR;

	stack = kcalloc(ABX_MAX_DEPTH, sizeof(*stack), GFP_KERNEL);
	if (!stack)
		return ABX_PARSE_ERROR;

	while (abx_has_bytes(&reader, 1)) {
		struct abx_string name;
		u8 event, token, type;
		int ret;

		if (abx_read_u8(&reader, &event))
			goto out;
		token = event & 0x0f;
		type = event & 0xf0;

		switch (token) {
		case ABX_TOKEN_START_DOCUMENT:
			/*
			 * BinaryXmlSerializer writes START_DOCUMENT as
			 * TYPE_NULL|0 (0x10); older fixtures used bare 0.
			 */
			if (started || root_seen || (type && type != ABX_TYPE_NULL))
				goto out;
			started = true;
			break;
		case ABX_TOKEN_END_DOCUMENT:
			if (!started || !root_closed || depth ||
			    (type && type != ABX_TYPE_NULL) || reader.pos != reader.len)
				goto out;
			complete = true;
			goto out;
		case ABX_TOKEN_START_TAG: {
			bool is_package;
			bool is_sigs;
			bool is_cert;

			if (root_closed || depth == ABX_MAX_DEPTH)
				goto out;
			/*
			 * startTag() writes TYPE_STRING_INTERNED|START_TAG (0x32)
			 * followed by writeInternedUTF(); accept the bare token
			 * and plain-string variants as well.
			 */
			if (type == ABX_TYPE_STRING) {
				if (abx_read_string(&reader, &name))
					goto out;
			} else if (type == 0 || type == ABX_TYPE_STRING_INTERNED) {
				if (abx_read_interned(&reader, &name))
					goto out;
			} else {
				goto out;
			}
			/* Some ABX writers omit START_DOCUMENT; accept either form. */
			started = true;

			is_package = depth == 1 && abx_string_eq(&name, "package");
			is_sigs = package_depth && depth == package_depth && !sigs_depth &&
				  abx_string_eq(&name, "sigs");
			is_cert = sigs_depth && depth == sigs_depth && !package_cert_seen &&
				  abx_string_eq(&name, "cert");

			if (!depth) {
				if (root_seen || !abx_string_eq(&name, "packages"))
					goto out;
				root_seen = true;
			}

			if (is_package) {
				memset(&current_package, 0, sizeof(current_package));
				package_depth = depth + 1;
				sigs_depth = 0;
				package_cert_seen = false;
			}
			if (is_sigs)
				sigs_depth = depth + 1;
			ret = abx_read_attributes(&reader, is_package, is_cert, &current_package);
			if (ret)
				goto out;
			if (is_cert && current_package.cert)
				package_cert_seen = true;

			stack[depth++].name = name;

			if (is_cert && current_package.cert && !found &&
			    match(current_package.cert, current_package.cert_len, ctx)) {
				if (!current_package.package.name[0])
					goto out;
				matched_package = current_package.package;
				found = true;
			}
			break;
		}
		case ABX_TOKEN_END_TAG:
			if (!started || !depth)
				goto out;
			/* endTag() writes TYPE_STRING_INTERNED|END_TAG (0x33). */
			if (type == ABX_TYPE_STRING) {
				if (abx_read_string(&reader, &name))
					goto out;
			} else if (type == 0 || type == ABX_TYPE_STRING_INTERNED) {
				if (abx_read_interned(&reader, &name))
					goto out;
			} else {
				goto out;
			}
			if (stack[depth - 1].name.len != name.len ||
			    memcmp(stack[depth - 1].name.data, name.data, name.len))
				goto out;

			if (depth == sigs_depth)
				sigs_depth = 0;
			if (depth == package_depth) {
				package_depth = 0;
				sigs_depth = 0;
				package_cert_seen = false;
			}
			depth--;
			if (!depth)
				root_closed = true;
			break;
		case ABX_TOKEN_TEXT:
		case 5: /* CDSECT */
		case 6: /* ENTITY_REF */
		case 7: /* IGNORABLE_WHITESPACE */
		case 8: /* PROCESSING_INSTRUCTION */
		case 9: /* COMMENT */
		case 10: /* DOCDECL */
			if (!started || (token == 10 && root_seen) ||
			    ((!root_seen || root_closed) && token != 7 && token != 8 &&
			     token != 9 && token != 10) ||
			    abx_read_text(&reader, type))
				goto out;
			break;
		default:
			/* Includes stray attribute events and unsupported tokens. */
			goto out;
		}
	}

out:
	kfree(reader.interned);
	kfree(stack);
	if (!complete)
		return ABX_PARSE_ERROR;
	if (!found)
		return ABX_PACKAGE_NOT_FOUND;

	*out = matched_package;
	return ABX_PACKAGE_FOUND;
}
