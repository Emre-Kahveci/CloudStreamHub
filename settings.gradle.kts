rootProject.name = "CloudStreamTR"

// Auto-discovery of provider modules
val ignoredDirs = listOf(
    "tools",
    "docs",
    "config",
    "legacy",
    ".github",
    "gradle",
    "reports",
    "site",
    "core"
)

val disabled = listOf(
    "AnimeciX",
    "BelgeselX",
    "CizgiMax",
    "DDizi",
    "DiziLife",
    "DiziMom",
    "DiziPal",
    "DiziYou",
    "Dizigecesi",
    "Dizilla",
    "DramaDizilerim",
    "FilmHane",
    "FilmMakinesi",
    "FilmModu",
    "HDFilmCehennemi",
    "HDFilmDelisi",
    "JetFilmIzle",
    "RareFilmm",
    "SetFilmIzle",
    "Sinewix",
    "TurkAnime",
    "WebDramaTurkey",
    "YesilCamTv"
)

File(rootDir, ".").eachDir { dir ->
    if (!ignoredDirs.contains(dir.name) && !disabled.contains(dir.name) && File(dir, "build.gradle.kts").exists()) {
        include(dir.name)
    }
}

fun File.eachDir(block: (File) -> Unit) {
    listFiles()?.filter { it.isDirectory }?.forEach { block(it) }
}
