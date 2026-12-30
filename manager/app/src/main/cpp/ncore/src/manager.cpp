// SPDX-License-Identifier: GPL-3.0-or-later
#include "manager.hpp"

#include "defs.hpp"
#include "util.hpp"

#include <sys/stat.h>

#include <cerrno>
#include <cstdint>
#include <cstring>
#include <optional>
#include <stdexcept>
#include <string>
#include <vector>

namespace nc {

namespace {

// ---- ABX (Android Binary XML) reader ---- //

constexpr uint8_t kAbxTokenStartDocument = 0;
constexpr uint8_t kAbxTokenEndDocument = 1;
constexpr uint8_t kAbxTokenStartTag = 2;
constexpr uint8_t kAbxTokenEndTag = 3;
constexpr uint8_t kAbxTokenText = 4;
constexpr uint8_t kAbxTokenAttribute = 15;

constexpr uint8_t kAbxTypeNull = 0x10;
constexpr uint8_t kAbxTypeString = 0x20;
constexpr uint8_t kAbxTypeStringInterned = 0x30;
constexpr uint8_t kAbxTypeBytesHex = 0x40;
constexpr uint8_t kAbxTypeBytesBase64 = 0x50;
constexpr uint8_t kAbxTypeInt = 0x60;
constexpr uint8_t kAbxTypeIntHex = 0x70;
constexpr uint8_t kAbxTypeLong = 0x80;
constexpr uint8_t kAbxTypeLongHex = 0x90;
constexpr uint8_t kAbxTypeFloat = 0xa0;
constexpr uint8_t kAbxTypeDouble = 0xb0;
constexpr uint8_t kAbxTypeBooleanTrue = 0xc0;
constexpr uint8_t kAbxTypeBooleanFalse = 0xd0;

constexpr uint16_t kAbxInternedSentinel = 0xffff;
constexpr size_t kAbxMaxInternedStrings = 512;

constexpr char kAbxMagic[4] = {'A', 'B', 'X', '\0'};

std::string utf8_lossy(const uint8_t *data, size_t len) {
    std::string out;
    out.reserve(len);
    auto replacement = [&out]() {
        out.push_back('\xEF');
        out.push_back('\xBF');
        out.push_back('\xBD');
    };
    size_t i = 0;
    while (i < len) {
        uint8_t b = data[i];
        if (b < 0x80) {
            out.push_back(static_cast<char>(b));
            i++;
            continue;
        }
        size_t need = 0;
        if (b >= 0xC2 && b <= 0xDF)
            need = 1;
        else if (b >= 0xE0 && b <= 0xEF)
            need = 2;
        else if (b >= 0xF0 && b <= 0xF4)
            need = 3;
        else {
            replacement();
            i++;
            continue;
        }
        size_t avail = len - i - 1;
        size_t take = 0;
        bool valid = true;
        for (size_t k = 0; k < need; k++) {
            if (k >= avail) {
                valid = false;
                break;
            }
            uint8_t c = data[i + 1 + k];
            bool ok;
            if (k == 0) {
                if (b == 0xE0)
                    ok = c >= 0xA0 && c <= 0xBF;
                else if (b == 0xED)
                    ok = c >= 0x80 && c <= 0x9F;
                else if (b == 0xF0)
                    ok = c >= 0x90 && c <= 0xBF;
                else if (b == 0xF4)
                    ok = c >= 0x80 && c <= 0x8F;
                else
                    ok = c >= 0x80 && c <= 0xBF;
            } else {
                ok = c >= 0x80 && c <= 0xBF;
            }
            if (!ok) {
                valid = false;
                break;
            }
            take = k + 1;
        }
        if (valid && take == need) {
            out.append(reinterpret_cast<const char *>(data + i), need + 1);
            i += need + 1;
        } else {
            replacement();
            i += 1 + take;
        }
    }
    return out;
}

std::string truncate_to_string(const std::vector<uint8_t> &data, size_t max) {
    size_t n = data.size() < max ? data.size() : max;
    return utf8_lossy(data.data(), n);
}

bool bytes_equal(const std::vector<uint8_t> &data, const char *lit) {
    size_t n = std::strlen(lit);
    return data.size() == n &&
           (n == 0 || std::memcmp(data.data(), lit, n) == 0);
}

struct AbxReader {
    const std::vector<uint8_t> &buf;
    size_t pos;
    std::vector<std::vector<uint8_t>> interned;

    std::optional<uint8_t> read_byte() {
        if (pos >= buf.size())
            return std::nullopt;
        return buf[pos++];
    }

    std::optional<uint16_t> read_u16() {
        if (buf.size() - pos < 2)
            return std::nullopt;
        uint16_t v = static_cast<uint16_t>(
            (static_cast<uint16_t>(buf[pos]) << 8) | buf[pos + 1]);
        pos += 2;
        return v;
    }

    std::optional<uint64_t> read_u64() {
        if (buf.size() - pos < 8)
            return std::nullopt;
        uint64_t v = 0;
        for (size_t i = 0; i < 8; i++)
            v = (v << 8) | buf[pos + i];
        pos += 8;
        return v;
    }

    std::optional<std::vector<uint8_t>> read_utf() {
        auto n = read_u16();
        if (!n)
            return std::nullopt;
        size_t len = *n;
        if (buf.size() - pos < len)
            return std::nullopt;
        std::vector<uint8_t> s(buf.begin() + static_cast<std::ptrdiff_t>(pos),
                               buf.begin() + static_cast<std::ptrdiff_t>(pos + len));
        pos += len;
        return s;
    }

    std::optional<std::vector<uint8_t>> read_interned() {
        auto r = read_u16();
        if (!r)
            return std::nullopt;
        if (*r == kAbxInternedSentinel) {
            auto s = read_utf();
            if (!s)
                return std::nullopt;
            if (interned.size() >= kAbxMaxInternedStrings)
                return std::nullopt;
            interned.push_back(*s);
            return interned.back();
        }
        if (*r < interned.size())
            return interned[*r];
        return std::nullopt;
    }
};

void assign_string(const std::vector<uint8_t> &aname,
                   std::vector<uint8_t> s,
                   std::optional<std::vector<uint8_t>> &name_attr,
                   std::optional<std::vector<uint8_t>> &code_attr,
                   std::optional<std::vector<uint8_t>> &nlib_attr) {
    if (bytes_equal(aname, "name"))
        name_attr = std::move(s);
    else if (bytes_equal(aname, "codePath"))
        code_attr = std::move(s);
    else if (bytes_equal(aname, "nativeLibraryPath"))
        nlib_attr = std::move(s);
}

bool read_attr(AbxReader &r, uint8_t typ, const std::vector<uint8_t> &aname,
               bool is_cert, std::optional<std::vector<uint8_t>> &cert,
               std::optional<std::vector<uint8_t>> &name_attr,
               std::optional<std::vector<uint8_t>> &code_attr,
               std::optional<std::vector<uint8_t>> &nlib_attr) {
    switch (typ) {
    case kAbxTypeBytesHex:
    case kAbxTypeBytesBase64: {
        auto blen = r.read_u16();
        if (!blen)
            return false;
        size_t len = *blen;
        if (r.buf.size() - r.pos < len)
            return false;
        if (is_cert && bytes_equal(aname, "key")) {
            cert.emplace(r.buf.begin() + static_cast<std::ptrdiff_t>(r.pos),
                         r.buf.begin() + static_cast<std::ptrdiff_t>(r.pos + len));
        }
        r.pos += len;
        return true;
    }
    case kAbxTypeString: {
        auto s = r.read_utf();
        if (!s)
            return false;
        assign_string(aname, std::move(*s), name_attr, code_attr, nlib_attr);
        return true;
    }
    case kAbxTypeStringInterned: {
        auto s = r.read_interned();
        if (!s)
            return false;
        assign_string(aname, std::move(*s), name_attr, code_attr, nlib_attr);
        return true;
    }
    case kAbxTypeInt:
    case kAbxTypeIntHex:
    case kAbxTypeFloat:
        if (r.buf.size() - r.pos < 4)
            return false;
        r.pos += 4;
        return true;
    case kAbxTypeLong:
    case kAbxTypeLongHex:
    case kAbxTypeDouble:
        return r.read_u64().has_value();
    case kAbxTypeBooleanTrue:
    case kAbxTypeBooleanFalse:
    case kAbxTypeNull:
        return true;
    default:
        return false;
    }
}

enum class AbxOutcomeKind { Found, NotFound, ParseError };

struct AbxOutcome {
    AbxOutcomeKind kind = AbxOutcomeKind::ParseError;
    Package package;
};

template <typename MatchFn>
AbxOutcome find_package_by_cert(const std::vector<uint8_t> &buf,
                                MatchFn match_fn) {
    if (buf.size() < sizeof(kAbxMagic) ||
        std::memcmp(buf.data(), kAbxMagic, sizeof(kAbxMagic)) != 0)
        return {AbxOutcomeKind::ParseError, {}};

    AbxReader r{buf, sizeof(kAbxMagic), {}};
    int depth = 0;
    int pkg_depth = -1;
    int sigs_depth = -1;
    Package pkg;
    std::optional<std::vector<uint8_t>> cert;
    bool cert_checked = false;
    bool document_complete = false;

    while (r.pos < r.buf.size()) {
        auto ev = r.read_byte();
        if (!ev)
            break;
        uint8_t tok = *ev & 0x0f;
        uint8_t typ = *ev & 0xf0;
        if (tok == kAbxTokenStartDocument) {
            continue;
        } else if (tok == kAbxTokenEndDocument) {
            document_complete = depth == 0;
            break;
        } else if (tok == kAbxTokenStartTag) {
            auto tag_name = r.read_interned();
            if (!tag_name)
                return {AbxOutcomeKind::ParseError, {}};
            depth += 1;
            bool is_sigs = pkg_depth > 0 && sigs_depth < 0 &&
                           depth == pkg_depth + 1 &&
                           bytes_equal(*tag_name, "sigs");
            bool is_cert = sigs_depth > 0 && depth == sigs_depth + 1 &&
                           bytes_equal(*tag_name, "cert");
            std::optional<std::vector<uint8_t>> name_attr;
            std::optional<std::vector<uint8_t>> code_attr;
            std::optional<std::vector<uint8_t>> nlib_attr;
            while (true) {
                size_t save = r.pos;
                auto ev2 = r.read_byte();
                if (!ev2) {
                    r.pos = save;
                    break;
                }
                if ((*ev2 & 0x0f) != kAbxTokenAttribute) {
                    r.pos = save;
                    break;
                }
                uint8_t typ2 = *ev2 & 0xf0;
                auto aname = r.read_interned();
                if (!aname)
                    return {AbxOutcomeKind::ParseError, {}};
                if (!read_attr(r, typ2, *aname, is_cert, cert, name_attr,
                               code_attr, nlib_attr))
                    return {AbxOutcomeKind::ParseError, {}};
            }
            bool is_pkg = pkg_depth < 0 && bytes_equal(*tag_name, "package");
            if (is_pkg) {
                pkg_depth = depth;
                cert.reset();
                cert_checked = false;
                pkg = Package{};
                pkg.name = truncate_to_string(name_attr.value_or(
                                                  std::vector<uint8_t>{}),
                                              255);
                pkg.code_path = truncate_to_string(
                    code_attr.value_or(std::vector<uint8_t>{}), 255);
                pkg.native_lib_path = truncate_to_string(
                    nlib_attr.value_or(std::vector<uint8_t>{}), 255);
            }
            if (is_sigs)
                sigs_depth = depth;
            if (cert) {
                auto c = std::move(*cert);
                cert.reset();
                if (!cert_checked) {
                    cert_checked = true;
                    if (match_fn(c)) {
                        pkg.cert = std::move(c);
                        return {AbxOutcomeKind::Found, std::move(pkg)};
                    }
                }
            }
        } else if (tok == kAbxTokenEndTag) {
            if (!r.read_interned())
                return {AbxOutcomeKind::ParseError, {}};
            if (depth == pkg_depth) {
                pkg_depth = -1;
                cert.reset();
            }
            if (depth == sigs_depth)
                sigs_depth = -1;
            depth -= 1;
            if (depth < 0)
                return {AbxOutcomeKind::ParseError, {}};
        } else if (tok == kAbxTokenText || (tok >= 5 && tok <= 10)) {
            switch (typ) {
            case kAbxTypeString: {
                auto n = r.read_u16();
                if (!n)
                    return {AbxOutcomeKind::ParseError, {}};
                size_t len = *n;
                if (r.buf.size() - r.pos < len)
                    return {AbxOutcomeKind::ParseError, {}};
                r.pos += len;
                break;
            }
            case kAbxTypeStringInterned:
                if (!r.read_interned())
                    return {AbxOutcomeKind::ParseError, {}};
                break;
            case kAbxTypeNull:
                break;
            default:
                return {AbxOutcomeKind::ParseError, {}};
            }
        } else {
            return {AbxOutcomeKind::ParseError, {}};
        }
    }

    if (document_complete)
        return {AbxOutcomeKind::NotFound, {}};
    return {AbxOutcomeKind::ParseError, {}};
}

std::optional<uint8_t> hex_nibble(char b) {
    if (b >= '0' && b <= '9')
        return static_cast<uint8_t>(b - '0');
    if (b >= 'a' && b <= 'f')
        return static_cast<uint8_t>(b - 'a' + 10);
    if (b >= 'A' && b <= 'F')
        return static_cast<uint8_t>(b - 'A' + 10);
    return std::nullopt;
}

} // namespace

CertHash parse_cert_hash(const std::string &hex) {
    if (hex.size() != kManagerCertHashLen * 2) {
        throw std::runtime_error("cert hash must be " +
                                 std::to_string(kManagerCertHashLen * 2) +
                                 " hex characters, got " +
                                 std::to_string(hex.size()));
    }
    CertHash out{};
    for (size_t i = 0; i < kManagerCertHashLen; i++) {
        auto hi = hex_nibble(hex[2 * i]);
        if (!hi)
            throw std::runtime_error("invalid hex at position " +
                                     std::to_string(2 * i));
        auto lo = hex_nibble(hex[2 * i + 1]);
        if (!lo)
            throw std::runtime_error("invalid hex at position " +
                                     std::to_string(2 * i + 1));
        out[i] = static_cast<uint8_t>((*hi << 4) | *lo);
    }
    return out;
}

Package verify_package_signature(const std::string &packages_xml,
                                 const CertHash &cert_hash) {
    struct stat st {};
    if (stat(packages_xml.c_str(), &st) != 0)
        throw std::runtime_error("stat " + packages_xml + ": " + strerror(errno));
    uint64_t fsize = st.st_size < 0 ? 0 : static_cast<uint64_t>(st.st_size);
    if (fsize < 4 || fsize > kMaxPackagesXmlSize)
        throw std::runtime_error("invalid " + packages_xml + " size: " +
                                 std::to_string(fsize));
    std::vector<uint8_t> buf;
    try {
        buf = read_binary_file(packages_xml);
    } catch (const std::exception &e) {
        throw std::runtime_error("read " + packages_xml + ": " + e.what());
    }
    static const uint8_t empty_byte = 0;
    auto outcome = find_package_by_cert(buf, [&](const std::vector<uint8_t> &cert) {
        const uint8_t *ptr = cert.empty() ? &empty_byte : cert.data();
        auto hash = sha256_bytes(ptr, cert.size());
        return hash == cert_hash;
    });
    switch (outcome.kind) {
    case AbxOutcomeKind::Found:
        return std::move(outcome.package);
    case AbxOutcomeKind::NotFound:
        throw std::runtime_error("no package signed with the manager certificate");
    case AbxOutcomeKind::ParseError:
        throw std::runtime_error("cannot parse " + packages_xml);
    }
    throw std::runtime_error("cannot parse " + packages_xml);
}

} // namespace nc
