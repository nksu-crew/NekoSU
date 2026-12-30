// SPDX-License-Identifier: GPL-3.0-or-later
// clang++ -std=c++17 -Wall -Wextra -Werror tests/pty_drain.cpp -o pty_drain
#include <cassert>
#include <poll.h>
#include <sys/socket.h>
#include "../src/pty.cpp"

int main() {
    alarm(5);
    int source[2], sink[2];
    assert(socketpair(AF_UNIX, SOCK_STREAM, 0, source) == 0);
    assert(pipe(sink) == 0);
    assert(fcntl(sink[1], F_SETPIPE_SZ, 4096) == 4096);
    const std::string payload(32768, 'p');
    assert(write(source[1], payload.data(), payload.size()) == ssize_t(payload.size()));
    close(source[1]);
    std::thread relay([&] {
        pump(source[0], sink[1]);
        close(sink[1]);
    });
    // Force backpressure while the relay drains the closed source.
    pollfd reader{sink[0], POLLIN, 0};
    assert(poll(&reader, 1, 1000) == 1);
    usleep(350000);
    std::string output;
    char buffer[4096];
    ssize_t n;
    while ((n = read(sink[0], buffer, sizeof(buffer))) > 0) output.append(buffer, n);
    relay.join();
    return n == 0 && output == payload ? 0 : 1;
}
