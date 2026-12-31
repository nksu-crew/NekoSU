// SPDX-License-Identifier: GPL-3.0-or-later

#include <jni.h>

#include <optional>
#include <string>
#include <vector>

#include <nativehelper/scoped_utf_chars.h>

#include "boot.hpp"
#include "jni_util.hpp"
#include "root_file.hpp"

using nekosu::jni::new_string;
using nekosu::jni::patch_init_boot;
using nekosu::jni::read_root_file;

extern "C" {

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
