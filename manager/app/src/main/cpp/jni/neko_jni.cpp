// SPDX-License-Identifier: GPL-3.0-or-later

#include <android/log.h>
#include <dirent.h>
#include <fcntl.h>
#include <jni.h>
#include <signal.h>
#include <sys/ioctl.h>
#include <sys/prctl.h>
#include <sys/stat.h>
#include <sys/wait.h>
#include <unistd.h>

#include <cerrno>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>

#include <nativehelper/scoped_utf_chars.h>

#include "uapi/ioctl.h"
#include "nksu_store.h"
#include "boot.h"

#define TAG "NekoSU/Native"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace
{

constexpr const char *kCtlName = "[fmac_ctl]";
constexpr size_t kVersionBuf = 64;
constexpr size_t kFeatureBuf = NKSU_FEATURE_TEXT_MAX;

int g_ctl_fd = -1;

int scan_ctl_fd()
{
	DIR *dir = opendir("/proc/self/fd");
	if (dir == nullptr)
		return -1;

	int found = -1;
	while (dirent *entry = readdir(dir)) {
		if (entry->d_name[0] == '.')
			continue;

		char path[64];
		std::snprintf(path, sizeof(path), "/proc/self/fd/%s", entry->d_name);

		char buf[256];
		const ssize_t len = readlink(path, buf, sizeof(buf) - 1);
		if (len <= 0)
			continue;
		buf[len] = '\0';

		const std::string target(buf, static_cast<size_t>(len));
		if (target.ends_with(kCtlName)) {
			found = std::atoi(entry->d_name);
			break;
		}
	}

	closedir(dir);
	return found;
}

int ctl_fd()
{
	if (g_ctl_fd >= 0)
		return g_ctl_fd;

	errno = 0;
	const int ret = prctl(NKSU_PRCTL_GET_CTL_FD, 0, 0, 0, 0);
	if (ret < 0 && errno != 0) {
		LOGW("get ctl fd failed op=%d err=%s (kernel module not loaded, or app is not manager)",
		     NKSU_PRCTL_GET_CTL_FD, std::strerror(errno));
	}

	const int fd = scan_ctl_fd();
	if (fd < 0) {
		LOGW("ctl channel unavailable path=%s", kCtlName);
		return -1;
	}
	g_ctl_fd = fd;
	LOGI("ctl fd acquired fd=%d", fd);
	return fd;
}

int ioc(uint32_t flag, void *data, size_t size)
{
	const int fd = ctl_fd();
	if (fd < 0)
		return -ENODEV;

	std::vector<uint8_t> buffer(8 + size);
	std::memcpy(buffer.data(), &flag, sizeof(flag));
	const auto len = static_cast<uint32_t>(size);
	std::memcpy(buffer.data() + 4, &len, sizeof(len));
	if (size != 0)
		std::memcpy(buffer.data() + 8, data, size);

	const int ret = ioctl(fd, IOC_CMD, buffer.data());
	if (ret < 0) {
		const int err = errno;
		LOGE("ioctl failed flag=%u size=%zu err=%s", flag, size, std::strerror(err));
		return -err;
	}
	if (size != 0)
		std::memcpy(data, buffer.data() + 8, size);
	return ret;
}

void put_u32(uint8_t *buf, size_t off, uint32_t value)
{
	std::memcpy(buf + off, &value, sizeof(value));
}

void put_u64(uint8_t *buf, size_t off, uint64_t value)
{
	std::memcpy(buf + off, &value, sizeof(value));
}

uint64_t get_u64(const uint8_t *buf, size_t off)
{
	uint64_t value = 0;
	std::memcpy(&value, buf + off, sizeof(value));
	return value;
}

void put_cstr(uint8_t *field, size_t cap, const char *value)
{
	if (cap == 0)
		return;
	const size_t len = std::strlen(value);
	const size_t n = len < cap - 1 ? len : cap - 1;
	std::memcpy(field, value, n);
	field[n] = '\0';
}

std::string cstr_to_string(const uint8_t *data, size_t size)
{
	const size_t end = [&] {
		for (size_t i = 0; i < size; ++i) {
			if (data[i] == '\0')
				return i;
		}
		return size;
	}();
	return std::string(reinterpret_cast<const char *>(data), end);
}

jstring new_string(JNIEnv *env, const std::string &value)
{
	return env->NewStringUTF(value.c_str());
}

constexpr size_t kReadChunk = 65536;

constexpr off_t kMaxRootFileBytes = 32LL * 1024 * 1024;

bool wait_child(pid_t pid)
{
	int status = 0;
	while (true) {
		if (waitpid(pid, &status, 0) >= 0)
			break;
		if (errno != EINTR)
			return false;
	}
	return WIFEXITED(status) && WEXITSTATUS(status) == 0;
}

[[noreturn]] void root_reader_child(const char *path, int pipe_write)
{
	if (setresuid(0, 0, 0) != 0 || getuid() != 0)
		_exit(1);

	const int file = open(path, O_RDONLY | O_CLOEXEC);
	if (file < 0)
		_exit(2);

	struct stat st{};
	if (fstat(file, &st) != 0 || !S_ISREG(st.st_mode) || st.st_size > kMaxRootFileBytes) {
		close(file);
		_exit(3);
	}

	uint8_t buffer[kReadChunk];
	while (true) {
		const ssize_t n = read(file, buffer, sizeof(buffer));
		if (n > 0) {
			ssize_t off = 0;
			while (off < n) {
				const ssize_t w = write(pipe_write, buffer + off,
							static_cast<size_t>(n - off));
				if (w > 0) {
					off += w;
				} else if (w < 0 && errno == EINTR) {
					continue;
				} else {
					close(file);
					_exit(4);
				}
			}
		} else if (n == 0) {
			break;
		} else if (errno != EINTR) {
			close(file);
			_exit(5);
		}
	}
	close(file);
	close(pipe_write);
	_exit(0);
}

template <typename Op> [[noreturn]] void store_child(Op op)
{
	if (setresuid(0, 0, 0) != 0 || getuid() != 0)
		_exit(1);
	const int32_t rc = op();
	if (rc != NKSU_STORE_OK) {
		LOGE("libstore: %s (rc=%d)", nksu_store_last_error(), rc);
	}
	_exit(rc == NKSU_STORE_OK ? 0 : 2);
}

bool persist_profile(uint32_t uid, uint32_t root_uid, uint64_t caps, int32_t ns, const char *domain)
{
	nksu_profile_entry entry = {};
	entry.uid = uid;
	entry.root_uid = root_uid;
	entry.caps = caps;
	entry.ns = ns;
	entry.domain = domain == nullptr ? "" : domain;

	const pid_t pid = fork();
	if (pid < 0)
		return false;
	if (pid == 0)
		store_child([&] { return nksu_store_profile_save(&entry); });
	return wait_child(pid);
}

bool remove_persisted_profile(uint32_t uid)
{
	const pid_t pid = fork();
	if (pid < 0)
		return false;
	if (pid == 0)
		store_child([&] { return nksu_store_profile_delete(uid); });
	return wait_child(pid);
}

bool persist_feature(int32_t id, uint64_t value)
{
	nksu_feature_entry entry = {};
	entry.id = id;
	entry.value = value;

	const pid_t pid = fork();
	if (pid < 0)
		return false;
	if (pid == 0)
		store_child([&] { return nksu_store_feature_save(&entry); });
	return wait_child(pid);
}

} // namespace

extern "C" {

JNIEXPORT jstring JNICALL Java_me_aqnya_nekosu_neko_NekoNative_nativeVersion(JNIEnv *env, jclass)
{
	uint8_t data[kVersionBuf] = {};
	if (ioc(IOC_GET_VERSION, data, sizeof(data)) < 0)
		return nullptr;
	return new_string(env, cstr_to_string(data, sizeof(data)));
}

JNIEXPORT jboolean JNICALL Java_me_aqnya_nekosu_neko_NekoNative_nativeAvailable(JNIEnv *, jclass)
{
	uint8_t data[kVersionBuf] = {};
	return ioc(IOC_GET_VERSION, data, sizeof(data)) >= 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL Java_me_aqnya_nekosu_neko_NekoNative_nativeRemoveProfile(JNIEnv *, jclass,
										jint uid)
{
	if (uid < 0) {
		LOGE("remove profile: negative uid %d", uid);
		return -1;
	}
	uint8_t data[FMAC_DATA_UID] = {};
	put_u32(data, FMAC_OFF_UID, static_cast<uint32_t>(uid));
	const int ret = ioc(IOC_REMOVE_PROFILE, data, sizeof(data));
	if (ret < 0 && ret != -ENOENT)
		LOGE("remove profile failed uid=%d ret=%d", uid, ret);

	if (!remove_persisted_profile(static_cast<uint32_t>(uid))) {
		LOGE("remove profile persist failed uid=%d", uid);
		return -1;
	}
	return 0;
}

JNIEXPORT jstring JNICALL Java_me_aqnya_nekosu_neko_NekoNative_nativeListProfiles(JNIEnv *env,
										  jclass)
{
	std::vector<uint8_t> data(NKSU_PROFILE_TEXT_MAX, 0);
	if (ioc(IOC_GET_PROFILES, data.data(), data.size()) < 0)
		return nullptr;
	return new_string(env, cstr_to_string(data.data(), data.size()));
}

JNIEXPORT jint JNICALL Java_me_aqnya_nekosu_neko_NekoNative_nativeSetProfile(JNIEnv *env, jclass,
									     jint uid, jlong caps,
									     jstring domain,
									     jint ns, jint root_uid)
{
	uint8_t data[FMAC_DATA_PROFILE] = {};
	put_u32(data, FMAC_OFF_UID, static_cast<uint32_t>(uid));
	put_u64(data, FMAC_OFF_CAPS, static_cast<uint64_t>(caps));

	char domain_buf[FMAC_OFF_NS - FMAC_OFF_DOMAIN] = {};

	const ScopedUtfChars domain_chars(env, domain);
	if (domain_chars.c_str() == nullptr)
		return -EINVAL;
	std::strncpy(domain_buf, domain_chars.c_str(), sizeof(domain_buf) - 1);
	put_cstr(data + FMAC_OFF_DOMAIN, FMAC_OFF_NS - FMAC_OFF_DOMAIN, domain_buf);

	put_u32(data, FMAC_OFF_NS, static_cast<uint32_t>(ns));
	put_u32(data, FMAC_OFF_ROOT_UID, static_cast<uint32_t>(root_uid));

	const int ret = ioc(IOC_SET_PROFILE, data, sizeof(data));
	if (ret < 0) {
		LOGE("set profile failed uid=%d ret=%d", uid, ret);
	}

	if (!persist_profile(static_cast<uint32_t>(uid), static_cast<uint32_t>(root_uid),
			     static_cast<uint64_t>(caps), ns, domain_buf)) {
		LOGE("persist profile failed uid=%d", uid);
		return -1;
	}
	return 0;
}

JNIEXPORT jstring JNICALL Java_me_aqnya_nekosu_neko_NekoNative_nativeFeatureList(JNIEnv *env,
										 jclass)
{
	std::vector<uint8_t> data(kFeatureBuf, 0);
	if (ioc(IOC_FEATURE_LIST, data.data(), data.size()) < 0)
		return nullptr;
	return new_string(env, cstr_to_string(data.data(), data.size()));
}

JNIEXPORT jlong JNICALL Java_me_aqnya_nekosu_neko_NekoNative_nativeFeatureGet(JNIEnv *, jclass,
									      jint id)
{
	uint8_t data[FMAC_DATA_FEATURE] = {};
	put_u32(data, 0, static_cast<uint32_t>(id));
	if (ioc(IOC_FEATURE_GET, data, sizeof(data)) < 0)
		return -1;
	return static_cast<jlong>(get_u64(data, FMAC_OFF_FEATURE_VALUE));
}

JNIEXPORT jint JNICALL Java_me_aqnya_nekosu_neko_NekoNative_nativeFeatureSet(JNIEnv *, jclass,
									     jint id, jlong value)
{
	uint8_t data[FMAC_DATA_FEATURE] = {};
	put_u32(data, 0, static_cast<uint32_t>(id));
	put_u64(data, FMAC_OFF_FEATURE_VALUE, static_cast<uint64_t>(value));

	const int ret = ioc(IOC_FEATURE_SET, data, sizeof(data));
	if (ret < 0)
		LOGE("set feature failed id=%d ret=%d", id, ret);

	if (!persist_feature(id, static_cast<uint64_t>(value))) {
		LOGE("persist feature failed id=%d", id);
		return -1;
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

	static const bool sigpipe_ignored = [] {
		signal(SIGPIPE, SIG_IGN);
		return true;
	}();
	(void)sigpipe_ignored;

	int pipe_fd[2];
	if (pipe(pipe_fd) != 0) {
		return nullptr;
	}

	const pid_t pid = fork();
	if (pid < 0) {
		close(pipe_fd[0]);
		close(pipe_fd[1]);
		return nullptr;
	}
	if (pid == 0) {
		close(pipe_fd[0]);
		root_reader_child(path.c_str(), pipe_fd[1]);
	}

	close(pipe_fd[1]);

	std::vector<uint8_t> data;
	uint8_t buffer[kReadChunk];
	while (true) {
		const ssize_t n = read(pipe_fd[0], buffer, sizeof(buffer));
		if (n > 0) {
			data.insert(data.end(), buffer, buffer + n);
		} else if (n == 0) {
			break;
		} else if (errno != EINTR) {
			break;
		}
	}
	close(pipe_fd[0]);

	if (!wait_child(pid) || data.empty())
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
	if (module.c_str() == nullptr) {
		return nullptr;
	}
	const ScopedUtfChars init(env, initPath);
	if (init.c_str() == nullptr) {
		return nullptr;
	}
	const ScopedUtfChars output(env, outputPath);
	if (output.c_str() == nullptr) {
		return nullptr;
	}

	LOGI("patch init_boot: image=%s module=%s init=%s out=%s", image.c_str(), module.c_str(),
	     init.c_str(), output.c_str());

	// libboot.so's ABI: returns 0/-1 and writes the error string through
	// err_out. err_out is dereferenced unconditionally on entry, so passing a
	// null or uninitialised pointer here is undefined behaviour (SIGSEGV).
	char *err = nullptr;
	const int ret = nksu_boot_patch_init_boot(image.c_str(), module.c_str(), init.c_str(),
						  output.c_str(), &err);

	if (ret == 0) {
		LOGI("patch init_boot: success");
		if (err != nullptr)
			nksu_boot_free_string(err);
		return nullptr;
	}

	if (err == nullptr) {
		LOGE("patch init_boot: failed (ret=%d) without error message", ret);
		return new_string(env, "patch init_boot failed");
	}

	LOGE("patch init_boot: failed (ret=%d): %s", ret, err);
	jstring result = new_string(env, err);
	nksu_boot_free_string(err);
	return result;
}

} // extern "C"
