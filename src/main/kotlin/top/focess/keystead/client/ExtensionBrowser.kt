package top.focess.keystead.client

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

internal enum class ExtensionBrowser(
    val address: String,
    private val macName: String,
    private val windowsPath: String,
    private val linuxName: String,
) {
    CHROME("chrome://extensions/", "Google Chrome", "Google/Chrome/Application/chrome.exe", "google-chrome"),
    EDGE("edge://extensions/", "Microsoft Edge", "Microsoft/Edge/Application/msedge.exe", "microsoft-edge");

    // Internal browser pages have no system-wide URL handler. Launch only the selected browser.
    internal fun launchCommand(
        os: String = System.getProperty("os.name"),
        environment: Map<String, String> = System.getenv(),
        home: Path = Path.of(System.getProperty("user.home")),
        executable: (Path) -> Boolean = { Files.isRegularFile(it) && Files.isExecutable(it) },
    ): List<String>? {
        val candidates = when {
            os.startsWith("Mac", ignoreCase = true) ->
                listOf(Path.of("/Applications"), home.resolve("Applications")).map {
                    it.resolve("$macName.app/Contents/MacOS/$macName")
                }
            os.startsWith("Windows", ignoreCase = true) ->
                listOf("ProgramFiles", "ProgramFiles(x86)", "LOCALAPPDATA").mapNotNull { name ->
                    environment[name]?.let { Path.of(it).resolve(windowsPath) }
                }
            os.startsWith("Linux", ignoreCase = true) ->
                listOf("/usr/bin", "/usr/local/bin").flatMap { listOf(Path.of(it, linuxName), Path.of(it, "$linuxName-stable")) }
            else -> emptyList()
        }
        val browser = candidates.firstOrNull { it.isAbsolute && executable(it) } ?: return null
        return listOf(browser.toString(), address)
    }

    fun openExtensions(): Boolean {
        val command = launchCommand() ?: return false
        return try {
            val process = ProcessBuilder(command)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
            process.outputStream.close()
            !process.waitFor(800, TimeUnit.MILLISECONDS) || process.exitValue() == 0
        } catch (_: IOException) {
            false
        }
    }
}
