package app.zvuk.player.ui

import java.io.File
import java.util.prefs.Preferences
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import javax.swing.filechooser.FileNameExtensionFilter

fun chooseBackgroundImage(): String? {
    var selected: File? = null
    val choose = {
        val chooser = JFileChooser().apply {
            dialogTitle = "Выберите картинку для фона"
            fileSelectionMode = JFileChooser.FILES_ONLY
            isAcceptAllFileFilterUsed = false
            fileFilter = FileNameExtensionFilter(
                "Изображения (JPG, PNG, WebP, BMP)",
                "jpg", "jpeg", "png", "webp", "bmp",
            )
            File(System.getProperty("user.home"), "Pictures")
                .takeIf { it.isDirectory }
                ?.let { currentDirectory = it }
        }
        if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
            selected = chooser.selectedFile
        }
    }
    if (SwingUtilities.isEventDispatchThread()) {
        choose()
    } else {
        SwingUtilities.invokeAndWait(choose)
    }
    return selected?.absolutePath
}

object CustomBackgroundStore {
    private const val KEY = "backgroundImage"
    private val preferences = Preferences.userNodeForPackage(CustomBackgroundStore::class.java)

    fun load(): String? = runCatching {
        preferences.get(KEY, null)?.takeIf { File(it).isFile }
    }.getOrNull()

    fun save(path: String?) {
        runCatching {
            if (path == null) {
                preferences.remove(KEY)
            } else {
                preferences.put(KEY, path)
            }
            preferences.flush()
        }
    }
}
