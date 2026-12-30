package dev.motty.features.code

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class ChangeKind(val letter: String) { MODIFIED("M"), ADDED("A"), DELETED("D"), UNTRACKED("U") }

enum class ChangeArea(val label: String) { STAGED("Staged"), UNSTAGED("Unstaged"), UNTRACKED("Untracked") }

data class FileChange(val path: String, val kind: ChangeKind, val area: ChangeArea, val added: Int, val removed: Int) {
    val name: String get() = path.substringAfterLast('/')
    val folder: String get() = path.substringBeforeLast('/', "")
}

data class Commit(val sha: String, val title: String, val author: String, val ago: String, val files: List<String>, val added: Int, val removed: Int)

data class Branch(val name: String, val current: Boolean, val ahead: Int, val behind: Int, val pr: String? = null, val ci: String? = null)

/** A row of the file tree, already flattened: [depth] is the indentation. */
data class FileNode(val path: String, val depth: Int, val directory: Boolean, val ignored: Boolean = false) {
    val name: String get() = path.trimEnd('/').substringAfterLast('/')
}

sealed interface DiffLine {
    data class Hunk(val header: String) : DiffLine

    data class Context(val old: Int, val new: Int, val text: String) : DiffLine

    data class Added(val new: Int, val text: String) : DiffLine

    data class Removed(val old: Int, val text: String) : DiffLine
}

/** Git state and files of the repository the terminal is in, as motty-host will serve them. */
interface CodeSource {
    val repo: String
    val branch: String
    val changes: List<FileChange>
    val history: List<Commit>
    val branches: List<Branch>
    val tree: List<FileNode>

    fun stage(path: String, staged: Boolean)

    fun diff(path: String): List<DiffLine>

    fun source(path: String): String
}

class FakeCodeSource : CodeSource {
    override val repo = "motty"
    override val branch = "main"

    private var list by mutableStateOf(
        listOf(
            FileChange("app/src/main/java/dev/motty/ui/SettingsScreen.kt", ChangeKind.MODIFIED, ChangeArea.STAGED, 18, 4),
            FileChange("app/src/main/java/dev/motty/nav/Navigator.kt", ChangeKind.MODIFIED, ChangeArea.UNSTAGED, 9, 2),
            FileChange("app/src/main/res/values/strings.xml", ChangeKind.MODIFIED, ChangeArea.UNSTAGED, 1, 1),
            FileChange("app/src/main/java/dev/motty/ui/SpacesScreen.kt", ChangeKind.UNTRACKED, ChangeArea.UNTRACKED, 64, 0),
        ),
    )
    override val changes: List<FileChange> get() = list

    override fun stage(path: String, staged: Boolean) {
        list = list.map {
            if (it.path != path) it else it.copy(area = if (staged) ChangeArea.STAGED else ChangeArea.UNSTAGED)
        }
    }

    override val history = listOf(
        Commit("d650735", "ci(snapshot): publish each push as a rolling snapshot", "Felix", "20h", listOf(".github/workflows/ci.yml"), 31, 0),
        Commit("f5ce5e7", "test: compose the toolbar, panel and settings", "Felix", "1d", listOf("app/src/androidTest/…/TerminalScreenTest.kt"), 67, 0),
        Commit("2a822fb", "fix: give focus back to the terminal", "Felix", "1d", listOf("app/src/main/…/TerminalScreen.kt"), 6, 2),
        Commit("44102f2", "feat: select, copy and paste in the terminal", "Felix", "2d", listOf("TerminalSurfaceView.kt", "TerminalSelection.kt"), 212, 18),
    )

    override val branches = listOf(
        Branch("main", current = true, ahead = 2, behind = 0, ci = "passing"),
        Branch("feat/spaces", current = false, ahead = 5, behind = 3, pr = "#12 Spaces view", ci = "running"),
        Branch("fix/reconnect-test", current = false, ahead = 1, behind = 0, pr = "#14 Reliable reconnect test", ci = "failing"),
    )

    override val tree = listOf(
        FileNode(".github/", 0, true),
        FileNode("app/", 0, true),
        FileNode("app/build/", 1, true, ignored = true),
        FileNode("app/src/", 1, true),
        FileNode("app/src/main/java/dev/motty/MainActivity.kt", 2, false),
        FileNode("app/src/main/java/dev/motty/MottyViewModel.kt", 2, false),
        FileNode("app/build.gradle.kts", 1, false),
        FileNode("host/", 0, true),
        FileNode("host/main.go", 1, false),
        FileNode("native/", 0, true),
        FileNode("local.properties", 0, false, ignored = true),
        FileNode("README.md", 0, false),
        FileNode("LICENSE", 0, false),
    )

    override fun diff(path: String): List<DiffLine> = listOf(
        DiffLine.Hunk("@@ -40,6 +40,9 @@ fun SettingsScreen("),
        DiffLine.Context(40, 40, "    MottyScaffold(Route.Settings, onBack = onBack) { padding ->"),
        DiffLine.Context(41, 41, "        Column(Modifier.fillMaxSize().padding(padding)) {"),
        DiffLine.Removed(42, "            SectionHeader(\"Hosts\")"),
        DiffLine.Added(42, "            SectionHeader(\"Connections\")"),
        DiffLine.Added(43, "            SettingsGroup {"),
        DiffLine.Added(44, "                SettingsRow(\"Hosts\", onClick = { onOpen(Route.Hosts) })"),
        DiffLine.Added(45, "            }"),
        DiffLine.Context(43, 46, "            SectionHeader(\"Agents\")"),
        DiffLine.Hunk("@@ -88,4 +91,5 @@"),
        DiffLine.Context(88, 91, "    }"),
        DiffLine.Removed(89, "    // TODO: appearance"),
        DiffLine.Added(92, "    SectionHeader(\"Appearance\")"),
        DiffLine.Added(93, "    SettingsGroup { ThemeRows() }"),
        DiffLine.Context(90, 94, "}"),
    )

    override fun source(path: String): String = when {
        path.endsWith(".md") -> "# motty\n\nA free Android terminal for AI coding agents over SSH and Mosh,\nwith tmux and agent push.\n\n## Build\n\n./gradlew assembleDebug\n"
        else -> "package dev.motty\n\n/** Sample file shown by the preview file browser. */\nclass Example {\n    fun greet(name: String) = \"Hello, \$name\"\n}\n"
    }
}
