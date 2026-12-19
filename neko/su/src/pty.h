// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

// Prepare a PTY relay when the caller has a terminal on stdout or stderr.
// Returns false if PTY setup failed, true when PTY is not applicable, or in
// the forked child after stdio has been redirected to the PTY slave. The parent
// does not return: it relays I/O and _exits with the shell's status.
bool prepare_pty();
