// SPDX-License-Identifier: GPL-3.0-or-later

#include <jni.h>

#include <vector>

#include <nativehelper/scoped_utf_chars.h>

#include "root_file.hpp"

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

} // extern "C"
