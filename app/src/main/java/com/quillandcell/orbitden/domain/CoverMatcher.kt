package com.quillandcell.orbitden.domain

/**
 * Finds the player's own cover art for a game, offline (pure, unit-tested). Looks for, in order:
 *  1. an image next to the game with the same name:      "RPG/Legend (USA).chd" + "RPG/Legend (USA).png"
 *     (disc tags are ignored, so "Legend (USA) (Disc 1).jpg" also matches a multi-disc game)
 *  2. a generic name in the game's own folder, if that folder holds only this game:
 *     "Legend/cover.jpg", "folder.png", "boxart.webp", "front.jpg"
 *  3. a same-named image anywhere in a covers-style folder ("covers", "boxart", "box art",
 *     "Named_Boxarts", "media"…), or in the separate covers folder the player chose
 *     (e.g. ES-DE's downloaded_media/saturn/covers).
 */
object CoverMatcher {
    val IMAGE_EXT = setOf("png", "jpg", "jpeg", "webp")
    private val GENERIC = listOf("cover", "folder", "boxart", "box", "front", "box_front", "boxfront")
    private val COVER_DIRS = Regex("""(^|/)(covers?|box ?arts?|named_boxarts|boxes|media|images|downloaded_media)(/|$)""", RegexOption.IGNORE_CASE)

    data class Image(val relativePath: String, val uri: String)

    fun isImage(name: String) = name.substringAfterLast('.', "").lowercase() in IMAGE_EXT

    /** "Legend of X (USA) (Disc 1).chd" -> "legend of x (usa)" */
    fun key(fileName: String): String {
        val name = fileName.substringAfterLast('/')
        val ext = name.substringAfterLast('.', "")
        val base = if (ext.length in 2..4 && ext.all(Char::isLetterOrDigit)) name.substringBeforeLast('.') else name   // keep "Dr. X"
        val noDisc = DiscGrouping.parseDiscNumber(base).first
        return noDisc.lowercase().replace(Regex("""[\s_]+"""), " ").trim()
    }

    private fun dirOf(path: String) = path.substringBeforeLast('/', "")

    class Index(images: List<Image>, extra: List<Image> = emptyList()) {
        private val sameDir = HashMap<Pair<String, String>, String>()     // (dir, key) -> uri
        private val generic = HashMap<String, String>()                    // dir -> uri
        private val anywhere = HashMap<String, String>()                   // key -> uri (cover-style dirs + extra)

        init {
            for (img in images) {
                val dir = dirOf(img.relativePath)
                val k = key(img.relativePath)
                sameDir.putIfAbsent(dir to k, img.uri)
                if (k in GENERIC) generic.putIfAbsent(dir, img.uri)
                if (COVER_DIRS.containsMatchIn(dir)) anywhere.putIfAbsent(k, img.uri)
            }
            for (img in extra) anywhere.putIfAbsent(key(img.relativePath), img.uri)
        }

        /**
         * @param candidates the game's names: its disc / playlist file paths and its title.
         * @param dir folder of the game's first disc; [dirHoldsOneGame] unlocks generic names there.
         */
        fun find(candidates: List<String>, dir: String, dirHoldsOneGame: Boolean): String? {
            val keys = candidates.map(::key).filter { it.isNotEmpty() }.distinct()
            for (k in keys) sameDir[dir to k]?.let { return it }
            if (dirHoldsOneGame) generic[dir]?.let { return it }
            for (k in keys) anywhere[k]?.let { return it }
            return null
        }
    }
}
