/* Portable Den: games run without any network. The app has the internet permission for one optional
 * feature (cover art, in Kotlin), so the core's own ways out are closed here: the linker sends these
 * calls to the functions below (see --wrap in CMakeLists.txt) and they fail as if there were no network. */
#include <errno.h>
#include <netdb.h>
#include <sys/socket.h>

struct ifaddrs;

int __wrap_socket(int domain, int type, int protocol) { (void)domain; (void)type; (void)protocol; errno = EACCES; return -1; }
int __wrap_connect(int fd, const struct sockaddr *addr, socklen_t len) { (void)fd; (void)addr; (void)len; errno = ENETUNREACH; return -1; }
int __wrap_getaddrinfo(const char *host, const char *service, const struct addrinfo *hints, struct addrinfo **res) {
	(void)host; (void)service; (void)hints;
	if (res) *res = 0;
	return EAI_FAIL;
}
struct hostent *__wrap_gethostbyname(const char *name) { (void)name; return 0; }
int __wrap_getifaddrs(struct ifaddrs **out) { if (out) *out = 0; errno = EACCES; return -1; }
