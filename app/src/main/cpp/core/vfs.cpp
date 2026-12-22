#include "vfs.h"

#include <dlfcn.h>

#include <dirent.h>
#include <strings.h>
#include <fcntl.h>
#include <sys/stat.h>
#include <unistd.h>

#include <atomic>
#include <cerrno>
#include <cstdio>
#include <mutex>

#include "libretro.h"

// Opaque handle types declared by libretro.h; the frontend defines them.
struct retro_vfs_file_handle {
    int fd = -1;
    std::string path;
};
struct retro_vfs_dir_handle {
    DIR* dir = nullptr;
    dirent* entry = nullptr;
    std::string path;
};

namespace orbit {
namespace {

std::mutex g_mutex;
std::shared_ptr<VfsProvider> g_provider;
std::string g_prefix = "/saf/";
std::atomic<int> g_virtualOpens{0}, g_posixOpens{0}, g_failedOpens{0};

std::shared_ptr<VfsProvider> providerFor(const char* path) {
    if (!path) return nullptr;
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_provider && std::string(path).rfind(g_prefix, 0) == 0) return g_provider;
    return nullptr;
}

// Disc sets made on Windows often disagree about upper and lower case ("GAME.CCD" + "Game.img",
// or a .cue naming "track.BIN"). The user's folders already ignore case (SafVfs); this does the
// same for games unpacked from a .zip or .7z.
int openIgnoringCase(const char* path, int flags) {
    const std::string full(path);
    const size_t slash = full.rfind('/');
    if (slash == std::string::npos) return -1;
    const std::string dir = full.substr(0, slash + 1), want = full.substr(slash + 1);
    DIR* d = ::opendir(dir.c_str());
    if (!d) return -1;
    int fd = -1;
    while (dirent* e = ::readdir(d)) {
        if (strcasecmp(e->d_name, want.c_str()) == 0) { fd = ::open((dir + e->d_name).c_str(), flags | O_CLOEXEC); break; }
    }
    ::closedir(d);
    return fd;
}

const char* vfsGetPath(retro_vfs_file_handle* h) { return h ? h->path.c_str() : nullptr; }

retro_vfs_file_handle* vfsOpen(const char* path, unsigned mode, unsigned /*hints*/) {
    if (!path || !*path) return nullptr;
    const bool write = mode & RETRO_VFS_FILE_ACCESS_WRITE;
    int fd = -1;
    if (auto p = providerFor(path)) {
        fd = p->openFd(path, write);
        if (fd >= 0) g_virtualOpens++;
    } else {
        int flags;
        if (mode == RETRO_VFS_FILE_ACCESS_READ) flags = O_RDONLY;
        else if ((mode & RETRO_VFS_FILE_ACCESS_READ_WRITE) == RETRO_VFS_FILE_ACCESS_READ_WRITE) flags = O_RDWR | O_CREAT;
        else flags = O_WRONLY | O_CREAT;
        if (write && !(mode & RETRO_VFS_FILE_ACCESS_UPDATE_EXISTING)) flags |= O_TRUNC;
        fd = ::open(path, flags | O_CLOEXEC, 0644);
        if (fd < 0 && !write && errno == ENOENT) fd = openIgnoringCase(path, flags);
        if (fd >= 0) g_posixOpens++;
    }
    if (fd < 0) { g_failedOpens++; return nullptr; }
    auto* h = new retro_vfs_file_handle;
    h->fd = fd;
    h->path = path;
    return h;
}

int vfsClose(retro_vfs_file_handle* h) {
    if (!h) return -1;
    int r = h->fd >= 0 ? ::close(h->fd) : 0;
    delete h;
    return r;
}

int64_t vfsSize(retro_vfs_file_handle* h) {
    struct stat st{};
    return h && fstat(h->fd, &st) == 0 ? int64_t(st.st_size) : -1;
}

int64_t vfsTell(retro_vfs_file_handle* h) {
    return h ? int64_t(lseek(h->fd, 0, SEEK_CUR)) : -1;
}

int64_t vfsSeek(retro_vfs_file_handle* h, int64_t offset, int whence) {
    if (!h) return -1;
    int w = whence == RETRO_VFS_SEEK_POSITION_CURRENT ? SEEK_CUR
          : whence == RETRO_VFS_SEEK_POSITION_END ? SEEK_END : SEEK_SET;
    return int64_t(lseek(h->fd, off_t(offset), w));   // libretro expects the new position
}

int64_t vfsRead(retro_vfs_file_handle* h, void* buf, uint64_t len) {
    if (!h) return -1;
    uint64_t done = 0;
    auto* p = static_cast<uint8_t*>(buf);
    while (done < len) {
        ssize_t n = ::read(h->fd, p + done, size_t(len - done));
        if (n < 0 && errno == EINTR) continue;
        if (n < 0) return done ? int64_t(done) : -1;
        if (n == 0) break;   // EOF
        done += uint64_t(n);
    }
    return int64_t(done);
}

int64_t vfsWrite(retro_vfs_file_handle* h, const void* buf, uint64_t len) {
    if (!h) return -1;
    uint64_t done = 0;
    auto* p = static_cast<const uint8_t*>(buf);
    while (done < len) {
        ssize_t n = ::write(h->fd, p + done, size_t(len - done));
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) return done ? int64_t(done) : -1;
        done += uint64_t(n);
    }
    return int64_t(done);
}

int vfsFlush(retro_vfs_file_handle* h) { return h ? 0 : -1; }   // unbuffered fds

int vfsRemove(const char* path) {
    if (providerFor(path)) return -1;   // never delete from the user's game folders
    return ::remove(path);
}

int vfsRename(const char* oldPath, const char* newPath) {
    if (providerFor(oldPath) || providerFor(newPath)) return -1;
    return ::rename(oldPath, newPath);
}

int64_t vfsTruncate(retro_vfs_file_handle* h, int64_t len) {
    return h && ftruncate(h->fd, off_t(len)) == 0 ? 0 : -1;
}

int vfsStat64(const char* path, int64_t* size) {
    if (!path) return 0;
    int64_t sz = 0;
    bool isDir = false;
    if (auto p = providerFor(path)) {
        if (!p->stat(path, &sz, &isDir)) return 0;
    } else {
        struct stat st{};
        if (::stat(path, &st) != 0) return 0;
        sz = st.st_size;
        isDir = S_ISDIR(st.st_mode);
    }
    if (size) *size = sz;
    return RETRO_VFS_STAT_IS_VALID | (isDir ? RETRO_VFS_STAT_IS_DIRECTORY : 0);
}

int vfsStat(const char* path, int32_t* size) {
    int64_t sz = 0;
    int r = vfsStat64(path, &sz);
    if (size) *size = sz > INT32_MAX ? INT32_MAX : int32_t(sz);
    return r;
}

int vfsMkdir(const char* dir) {
    if (providerFor(dir)) return -1;
    if (::mkdir(dir, 0755) == 0) return 0;
    return errno == EEXIST ? -2 : -1;
}

retro_vfs_dir_handle* vfsOpendir(const char* dir, bool /*includeHidden*/) {
    if (!dir || providerFor(dir)) return nullptr;   // the core only lists its system dir
    DIR* d = ::opendir(dir);
    if (!d) return nullptr;
    auto* h = new retro_vfs_dir_handle;
    h->dir = d;
    h->path = dir;
    return h;
}

bool vfsReaddir(retro_vfs_dir_handle* h) {
    if (!h) return false;
    h->entry = ::readdir(h->dir);
    return h->entry != nullptr;
}

const char* vfsDirentName(retro_vfs_dir_handle* h) { return h && h->entry ? h->entry->d_name : nullptr; }

bool vfsDirentIsDir(retro_vfs_dir_handle* h) {
    if (!h || !h->entry) return false;
    if (h->entry->d_type != DT_UNKNOWN) return h->entry->d_type == DT_DIR;
    struct stat st{};
    std::string full = h->path + "/" + h->entry->d_name;
    return ::stat(full.c_str(), &st) == 0 && S_ISDIR(st.st_mode);
}

int vfsClosedir(retro_vfs_dir_handle* h) {
    if (!h) return -1;
    int r = ::closedir(h->dir);
    delete h;
    return r;
}

const retro_vfs_interface kInterface = {
    vfsGetPath, vfsOpen, vfsClose, vfsSize, vfsTell, vfsSeek, vfsRead, vfsWrite, vfsFlush,
    vfsRemove, vfsRename, vfsTruncate, vfsStat, vfsMkdir, vfsOpendir, vfsReaddir,
    vfsDirentName, vfsDirentIsDir, vfsClosedir,
    vfsStat64,   // v4
};

}  // namespace

void setVfsProvider(std::shared_ptr<VfsProvider> provider, const std::string& prefix) {
    std::lock_guard<std::mutex> lock(g_mutex);
    g_provider = std::move(provider);
    g_prefix = prefix;
}

const retro_vfs_interface* vfsInterface() { return &kInterface; }

VfsStats vfsStats() { return {g_virtualOpens.load(), g_posixOpens.load(), g_failedOpens.load()}; }

void resetVfsStats() { g_virtualOpens = 0; g_posixOpens = 0; g_failedOpens = 0; }

bool readChdHeader(const std::string& coreLib, const std::string& path, uint8_t out[256]) {
    // The app loads the core library at start and never unloads it, so this only finds it again.
    void* lib = dlopen(coreLib.c_str(), RTLD_NOW | RTLD_LOCAL);
    if (!lib) return false;
    using Fn = int (*)(const retro_vfs_interface_info*, const char*, unsigned char*);
    auto fn = reinterpret_cast<Fn>(dlsym(lib, "retro_den_chd_header"));
    retro_vfs_interface_info info{kVfsVersion, const_cast<retro_vfs_interface*>(vfsInterface())};
    return fn && fn(&info, path.c_str(), out) != 0;
}

}  // namespace orbit
