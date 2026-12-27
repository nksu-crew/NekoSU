// SPDX-License-Identifier: GPL-3.0-or-later

#include <jni.h>

#include <cerrno>
#include <cstdint>
#include <cstring>
#include <optional>
#include <string>
#include <vector>

#include <nativehelper/scoped_utf_chars.h>

#include "uapi/ioctl.h"

#include "boot.hpp"
#include "jni_util.hpp"
#include "kzcall.hpp"
#include "logging.hpp"
#include "root_file.hpp"

using nc::kz_ioc;
using nekosu::jni::cstr_to_string;
using nekosu::jni::new_string;
using nekosu::jni::patch_init_boot;
using nekosu::jni::read_root_file;

extern "C" {

JNIEXPORT jstring JNICALL Java_me_aqnya_nekosu_neko_NekoNative_nativeVersion(JNIEnv *env, jclass)
{
	struct nksu_version_cmd cmd = {};
	if (kz_ioc(IOC_GET_VERSION, &cmd) < 0)
		return nullptr;
	return new_string(env, cstr_to_string(reinterpret_cast<const uint8_t *>(cmd.version),
					      sizeof(cmd.version)));
}

JNIEXPORT jboolean JNICALL Java_me_aqnya_nekosu_neko_NekoNative_nativeAvailable(JNIEnv *, jclass)
{
	struct nksu_version_cmd cmd = {};
	return kz_ioc(IOC_GET_VERSION, &cmd) >= 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL Java_me_aqnya_nekosu_neko_NekoNative_nativeRemoveProfile(JNIEnv *, jclass,
										jint uid)
{
	if (uid < 0) {
		LOGE("remove profile: negative uid %d", uid);
		return -1;
	}

	uint32_t data = static_cast<uint32_t>(uid);
	const int ret = kz_ioc(IOC_REMOVE_PROFILE, &data);
	if (ret < 0 && ret != -ENOENT) {
		LOGE("remove profile failed uid=%d ret=%d", uid, ret);
		return ret;
	}
	return 0;
}

JNIEXPORT jstring JNICALL Java_me_aqnya_nekosu_neko_NekoNative_nativeListProfiles(JNIEnv *env,
										  jclass)
{
	std::vector<uint8_t> data(NKSU_PROFILE_TEXT_MAX, 0);
	struct nksu_buf_cmd cmd = {};
	cmd.data = static_cast<__u64>(reinterpret_cast<uintptr_t>(data.data()));
	cmd.size = static_cast<__u32>(data.size());
	if (kz_ioc(IOC_GET_PROFILES, &cmd) < 0)
		return nullptr;
	return new_string(env, cstr_to_string(data.data(), data.size()));
}

JNIEXPORT jint JNICALL Java_me_aqnya_nekosu_neko_NekoNative_nativeSetProfile(JNIEnv *env, jclass,
									     jint uid, jlong caps,
									     jstring domain,
									     jint ns, jint root_uid)
{
	const ScopedUtfChars domain_chars(env, domain);
	if (domain_chars.c_str() == nullptr)
		return -EINVAL;

	nksu_profile profile = {};
	profile.uid = static_cast<__u32>(uid);
	profile.caps = static_cast<__u64>(caps);
	profile.ns = static_cast<__u32>(ns);
	profile.root_uid = static_cast<__u32>(root_uid);

	std::strncpy(profile.domain, domain_chars.c_str(), sizeof(profile.domain) - 1);
	profile.domain[sizeof(profile.domain) - 1] = '\0';

	const int ret = kz_ioc(IOC_SET_PROFILE, &profile);
	if (ret < 0) {
		LOGE("set profile failed uid=%d ret=%d", uid, ret);
		return ret;
	}
	return 0;
}

JNIEXPORT jstring JNICALL Java_me_aqnya_nekosu_neko_NekoNative_nativeFeatureList(JNIEnv *env,
										 jclass)
{
	struct nksu_feature_list_cmd cmd = {};
	if (kz_ioc(IOC_FEATURE_LIST, &cmd) < 0)
		return nullptr;
	return new_string(env, cstr_to_string(reinterpret_cast<const uint8_t *>(cmd.data),
					      sizeof(cmd.data)));
}

JNIEXPORT jlong JNICALL Java_me_aqnya_nekosu_neko_NekoNative_nativeFeatureGet(JNIEnv *, jclass,
									      jint id)
{
	struct nksu_uapi_feature feat = {};
	feat.key = static_cast<__u32>(id);
	if (kz_ioc(IOC_FEATURE_GET, &feat) < 0)
		return -1;
	return static_cast<jlong>(feat.value);
}

JNIEXPORT jint JNICALL Java_me_aqnya_nekosu_neko_NekoNative_nativeFeatureSet(JNIEnv *, jclass,
									     jint id, jlong value)
{
	struct nksu_uapi_feature feat = {};
	feat.key = static_cast<__u32>(id);
	feat.value = static_cast<__u32>(value);

	const int ret = kz_ioc(IOC_FEATURE_SET, &feat);
	if (ret < 0) {
		LOGE("set feature failed id=%d ret=%d", id, ret);
		return ret;
	}
	return 0;
}

JNIEXPORT jbyteArray JNICALL Java_me_aqnya_nekosu_neko_NekoNative_nativeReadRootFile(JNIEnv *env,
										     jclass,
										     jstring jpath)
{
	const ScopedUtfChars path(env, jpath);
	if (path.c_str() == nullptr)
		return nullptr;

	std::vector<uint8_t> data;
	if (!read_root_file(path.c_str(), data))
		return nullptr;

	jbyteArray result = env->NewByteArray(static_cast<jsize>(data.size()));
	if (result == nullptr)
		return nullptr;
	env->SetByteArrayRegion(result, 0, static_cast<jsize>(data.size()),
				reinterpret_cast<const jbyte *>(data.data()));
	return result;
}

JNIEXPORT jstring JNICALL Java_me_aqnya_nekosu_neko_NekoNative_nativePatchInitBoot(
	JNIEnv *env, jclass, jstring imagePath, jstring modulePath, jstring initPath,
	jstring outputPath)
{
	const ScopedUtfChars image(env, imagePath);
	if (image.c_str() == nullptr)
		return nullptr;
	const ScopedUtfChars module(env, modulePath);
	if (module.c_str() == nullptr)
		return nullptr;
	const ScopedUtfChars init(env, initPath);
	if (init.c_str() == nullptr)
		return nullptr;
	const ScopedUtfChars output(env, outputPath);
	if (output.c_str() == nullptr)
		return nullptr;

	const std::optional<std::string> error =
		patch_init_boot(image.c_str(), module.c_str(), init.c_str(), output.c_str());
	if (!error.has_value())
		return nullptr;
	return new_string(env, *error);
}

} // extern "C"
