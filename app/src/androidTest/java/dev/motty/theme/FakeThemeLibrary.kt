package dev.motty.theme

import java.io.IOException

/** Stands in for GitHub in the emulator tests, which must not depend on the network. */
object FakeThemeLibrary {
    private const val MOCHA = """
palette = 0=#45475a
palette = 1=#f38ba8
palette = 2=#a6e3a1
palette = 3=#f9e2af
palette = 4=#89b4fa
palette = 5=#f5c2e7
palette = 6=#94e2d5
palette = 7=#bac2de
palette = 8=#585b70
palette = 9=#f7aec2
palette = 10=#c2ecbf
palette = 11=#fcd682
palette = 12=#aeccfc
palette = 13=#f398da
palette = 14=#b1eae1
palette = 15=#a6adc8
background = #1e1e2e
foreground = #cdd6f4
cursor-color = #f5e0dc
cursor-text = #1e1e2e
selection-background = #f5e0dc
selection-foreground = #1e1e2e
"""

    private const val TOKYO_NIGHT = """
palette = 0=#15161e
palette = 1=#f7768e
palette = 2=#9ece6a
palette = 3=#e0af68
palette = 4=#7aa2f7
palette = 5=#bb9af7
palette = 6=#7dcfff
palette = 7=#a9b1d6
palette = 8=#414868
palette = 9=#ff899d
palette = 10=#9fe044
palette = 11=#faba4a
palette = 12=#8db0ff
palette = 13=#c7a9ff
palette = 14=#a4daff
palette = 15=#c0caf5
background = #1a1b26
foreground = #c0caf5
cursor-color = #c0caf5
cursor-text = #15161e
selection-background = #33467c
selection-foreground = #c0caf5
"""

    private const val TREE = """{"tree":[
{"path":"Catppuccin Mocha","mode":"100644","type":"blob","sha":"a"},
{"path":"TokyoNight","mode":"100644","type":"blob","sha":"b"}]}"""

    val online = TextFetcher { url, _ ->
        when (url) {
            ThemeCatalog.TREE_URL -> TREE
            ThemeCatalog.RAW_URL + "Catppuccin%20Mocha" -> MOCHA
            ThemeCatalog.RAW_URL + "TokyoNight" -> TOKYO_NIGHT
            else -> throw IOException("GitHub answered 404")
        }
    }

    val offline = TextFetcher { _, _ -> throw IOException("no connection") }

    const val MOCHA_BACKGROUND = 0x1E1E2E
    const val MOCHA_FOREGROUND = 0xCDD6F4
    const val MOCHA_RED = 0xF38BA8
    const val TOKYO_NIGHT_BACKGROUND = 0x1A1B26
}
