// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <array>
#include <cstdint>
#include <optional>
#include <string>
#include <utility>
#include <vector>

namespace nc {

inline constexpr size_t kManagerCertHashLen = 32;
using CertHash = std::array<uint8_t, kManagerCertHashLen>;

inline constexpr const char *kPackagesXmlPath = "/data/system/packages.xml";
inline constexpr uint64_t kMaxPackagesXmlSize = 8 * 1024 * 1024;

struct Package {
    std::vector<uint8_t> cert;
    std::string name;
    std::string code_path;
    std::string native_lib_path;
};

CertHash parse_cert_hash(const std::string &hex);
Package verify_package_signature(const std::string &packages_xml, const CertHash &cert_hash);

} // namespace nc
