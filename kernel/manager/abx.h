/* SPDX-License-Identifier: GPL-3.0-or-later */
#ifndef NKSU_MANAGER_ABX_H
#define NKSU_MANAGER_ABX_H

#include <linux/types.h>

/*
 * Minimal parser for Android Binary XML (ABX), the format
 * com.android.modules.utils.BinaryXmlSerializer produces. Used to obtain the
 * manager package's signing certificate, package name and UID from
 * /data/system/packages.xml.
 *
 * The wire format: every event is a single byte whose low nibble is an
 * XmlPullParser token and high nibble an optional value-type tag.  Strings are
 * a 2-byte big-endian length followed by Modified UTF-8.  Names written
 * through writeInternedUTF() are canonicalized: the first occurrence is a
 * 0xffff sentinel followed by the full string (appended to the intern table),
 * later occurrences a 2-byte big-endian index.
 */

struct abx_package {
	/* The package's own name attribute (its installed name). */
	char name[256];
	/* The package's user id: the numeric sharedUserId for a shared-user
	 * member, otherwise the numeric userId.  Both are written as ints. */
	u32 uid;
	bool has_uid;
};

/* Accept or reject a package by its DER certificate.  Return true to take it. */
typedef bool (*abx_cert_match)(const u8 *cert, size_t cert_len, void *ctx);

enum abx_result {
	ABX_PACKAGE_FOUND,
	/* The document was parsed to its end, but no package matched. */
	ABX_PACKAGE_NOT_FOUND,
	/* The document was truncated, malformed or could not be allocated. */
	ABX_PARSE_ERROR,
};

/*
 * Find the first <package> whose certificate is accepted by `match` and fill
 * `out` (including its name and user id).  Matching the signing certificate
 * means the manager is recognised no matter what package name it is installed
 * under, and lets the caller read the shared uid straight from the entry.
 *
 * A complete document with no match is reported separately from a parse error:
 * callers must not treat a transient short read as proof that the manager was
 * uninstalled.
 */
enum abx_result abx_find_package_by_cert(const u8 *buf, size_t len, abx_cert_match match, void *ctx,
					 struct abx_package *out);

#endif /* NKSU_MANAGER_ABX_H */
