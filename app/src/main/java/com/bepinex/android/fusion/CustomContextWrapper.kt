package com.bepinex.android.fusion

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.view.Display
import java.io.File

/** Routes game resources, launcher storage, and Activity services separately. */
class CustomContextWrapper(
    gameContext: Context,
    private val filesContext: Context,
    private val windowContext: Context,
    private val ownerActivity: Activity
) : ContextWrapper(gameContext) {
    // Unity tries System.load(nativeLibraryDir + "/libmain.so") before findLibrary.
    // Keep the game's shared ApplicationInfo intact for its own resources and libraries.
    private val gameInfo = ApplicationInfo(gameContext.applicationInfo).apply {
        val launcher = filesContext.applicationInfo
        dataDir = launcher.dataDir
        nativeLibraryDir = launcher.nativeLibraryDir
    }

    override fun getApplicationInfo(): ApplicationInfo = gameInfo

    override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences =
        filesContext.getSharedPreferences(name, mode)

    override fun getFilesDir(): File = filesContext.filesDir
    override fun getCacheDir(): File = filesContext.cacheDir
    override fun getExternalCacheDir(): File? = filesContext.externalCacheDir
    override fun getExternalCacheDirs(): Array<File> = filesContext.externalCacheDirs
    override fun getExternalFilesDir(type: String?): File? = filesContext.getExternalFilesDir(type)
    override fun getExternalFilesDirs(type: String?): Array<File> = filesContext.getExternalFilesDirs(type)

    override fun getSystemService(name: String): Any? = windowContext.getSystemService(name)
    override fun getDisplay(): Display? = GameDisplay.resolve(windowContext, filesContext, ownerActivity)

    override fun getApplicationContext(): Context = filesContext.applicationContext
    override fun getOpPackageName(): String =
        if (ToastHooks.useHostOpPackage) filesContext.packageName else super.getOpPackageName()
    override fun getObbDir(): File? = filesContext.obbDir
    override fun getObbDirs(): Array<File> = filesContext.obbDirs
}
