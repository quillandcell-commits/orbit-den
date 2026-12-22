// =============================================================================
//  libretro VFS (interface v4) served by the frontend.
//
//  The core (built with USE_LIBRETRO_VFS) routes EVERY file it opens — .cue,
//  .bin, .iso, .chd (libchdr), .pbp, .m3u, memory cards, BIOS — through these
//  functions. Paths under a registered prefix (e.g. "/saf/") are virtual: they
//  are handed to a VfsProvider, which on Android turns them into file
//  descriptors from the Storage Access Framework. Everything else is plain POSIX.
//
//  Virtual path layout:  /saf/<libraryFolderId>/<path/relative/to/that/folder>
//  so a .cue's relative "Track 1.bin" or an .m3u's "Disc 2.chd" resolve
//  naturally inside the user's folder, with no copying.
// =============================================================================
#pragma once
#include <cstdint>
#include <memory>
#include <string>

struct retro_vfs_interface;

namespace orbit {

class VfsProvider {
public:
    virtual ~VfsProvider() = default;
    // Returns a NEW file descriptor (the VFS takes ownership and closes it), or -1.
    virtual int openFd(const std::string& virtualPath, bool write) = 0;
    // Returns false if missing. size in bytes; isDir for folders.
    virtual bool stat(const std::string& virtualPath, int64_t* size, bool* isDir) = 0;
};

// Installs (or clears, with nullptr) the provider for paths starting with `prefix`.
void setVfsProvider(std::shared_ptr<VfsProvider> provider, const std::string& prefix = "/saf/");

const retro_vfs_interface* vfsInterface();
constexpr unsigned kVfsVersion = 4;

// First 256 bytes of a .chd disc's data track, read by the core library. False if it can't be read.
bool readChdHeader(const std::string& coreLib, const std::string& path, uint8_t out[256]);

// Diagnostics for tests: how many opens were served by the provider vs POSIX.
struct VfsStats { int virtualOpens = 0, posixOpens = 0, failedOpens = 0; };
VfsStats vfsStats();
void resetVfsStats();

}  // namespace orbit
