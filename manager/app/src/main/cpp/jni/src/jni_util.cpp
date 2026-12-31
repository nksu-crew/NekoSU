// SPDX-License-Identifier: GPL-3.0-or-later
#include "jni_util.hpp"

namespace nekosu::jni
{

jstring new_string(JNIEnv *env, const std::string &value)
{
	return env->NewStringUTF(value.c_str());
}

} // namespace nekosu::jni
