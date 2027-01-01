package dev.motty.theme

/** Theme files as the iTerm2-Color-Schemes repository serves them in its ghostty/ folder. */
object ThemeFixtures {
    val CATPPUCCIN_MOCHA = """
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
    """.trimIndent()

    val CATPPUCCIN_LATTE = """
        palette = 0=#bcc0cc
        palette = 1=#d20f39
        palette = 2=#40a02b
        palette = 3=#df8e1d
        palette = 4=#1e66f5
        palette = 5=#ea76cb
        palette = 6=#179299
        palette = 7=#5c5f77
        palette = 8=#acb0be
        palette = 9=#e7103f
        palette = 10=#46b02f
        palette = 11=#e49931
        palette = 12=#3878f6
        palette = 13=#ef95d7
        palette = 14=#19a1a8
        palette = 15=#6c6f85
        background = #eff1f5
        foreground = #4c4f69
        cursor-color = #dc8a78
        cursor-text = #eff1f5
        selection-background = #dc8a78
        selection-foreground = #eff1f5
    """.trimIndent()

    /** A theme that leaves out cursor and selection colours, as many do. */
    val MINIMAL = buildString {
        for (index in 0 until 16) appendLine("palette = $index=#%02x%02x%02x".format(index * 10, index * 10, index * 10))
        appendLine("background = #101010")
        appendLine("foreground = #e0e0e0")
    }

    /** The shape of GitHub's git-tree answer for the ghostty/ folder, cut down to four files. */
    val TREE_JSON = """
        {
          "sha": "6651c5af1909cef0d6e26ca2263936901884eb5e",
          "url": "https://api.github.com/repos/mbadolato/iTerm2-Color-Schemes/git/trees/6651c5a",
          "tree": [
            {
              "path": "Catppuccin Mocha",
              "mode": "100644",
              "type": "blob",
              "sha": "a1",
              "size": 475,
              "url": "https://api.github.com/repos/mbadolato/iTerm2-Color-Schemes/git/blobs/a1"
            },
            {
              "path": "TokyoNight",
              "mode": "100644",
              "type": "blob",
              "sha": "a2",
              "size": 475,
              "url": "https://api.github.com/repos/mbadolato/iTerm2-Color-Schemes/git/blobs/a2"
            },
            {
              "path": "Rothko \u2014 No. 4",
              "mode": "100644",
              "type": "blob",
              "sha": "a3",
              "size": 475,
              "url": "https://api.github.com/repos/mbadolato/iTerm2-Color-Schemes/git/blobs/a3"
            },
            {
              "path": "a folder",
              "mode": "040000",
              "type": "tree",
              "sha": "a4",
              "url": "https://api.github.com/repos/mbadolato/iTerm2-Color-Schemes/git/trees/a4"
            },
            {
              "path": "\uD83C\uDDFA\uD83C\uDDF8 U.S. Navy",
              "mode": "100644",
              "type": "blob",
              "sha": "a5",
              "size": 475,
              "url": "https://api.github.com/repos/mbadolato/iTerm2-Color-Schemes/git/blobs/a5"
            }
          ],
          "truncated": false
        }
    """.trimIndent()
}
