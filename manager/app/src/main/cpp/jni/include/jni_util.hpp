// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <jni.h>

#include <string>

namespace nekosu::jni
{

jstring new_string(JNIEnv *env, const std::string &value);

} // namespace nekosu::jni
