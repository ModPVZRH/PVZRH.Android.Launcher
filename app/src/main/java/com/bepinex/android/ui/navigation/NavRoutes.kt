package com.bepinex.android.ui.navigation

/**
 * Navigation route constants for Compose Navigation.
 */
object NavRoutes {
    const val MAIN = "main"
    const val MODPACK_DETAIL = "modpack_detail/{packageName}/{modpackName}"
    const val ABOUT = "about"
    const val CREDITS = "credits"
    const val LOG_VIEWER = "log_viewer/{packageName}/{modpackName}"
    const val LOG_VIEWER_SETTINGS = "log_viewer_settings"
    const val CONFIG_EDITOR = "config_editor/{packageName}/{modpackName}/{filePath}"
    const val VIEWER_SETTINGS = "viewer_settings"
    const val MOD_FILE_BROWSER = "mod_file_browser/{packageName}/{modpackName}"
    const val SAVE_IMPORT = "save_import/{packageName}"
    const val MARKET_MOD_DETAIL = "market_mod_detail/{modId}"

    fun modpackDetail(packageName: String, modpackName: String) =
        "modpack_detail/$packageName/$modpackName"
    fun settings(packageName: String) = "settings/$packageName"
    fun logViewer(packageName: String, modpackName: String) = "log_viewer/$packageName/$modpackName"
    fun configEditor(packageName: String, modpackName: String, filePath: String) =
        "config_editor/$packageName/${android.net.Uri.encode(modpackName)}/${android.net.Uri.encode(filePath)}"
    fun modFileBrowser(packageName: String, modpackName: String) =
        "mod_file_browser/$packageName/$modpackName"
    fun saveImport(packageName: String) = "save_import/$packageName"
    fun marketModDetail(modId: String) = "market_mod_detail/$modId"
}
