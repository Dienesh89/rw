package com.example.wallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.example.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

sealed class IwallImportResult {
    data class Success(val pack: InstalledIwallPack) : IwallImportResult()
    data class Error(val message: String) : IwallImportResult()
}

sealed class IwallExportTarget {
    data object StudyDepth : IwallExportTarget()
    data object RainyCafe : IwallExportTarget()
    data object AuroraLabV2 : IwallExportTarget()
    data class CustomPack(val pack: InstalledIwallPack) : IwallExportTarget()
    data object StarterTemplate : IwallExportTarget()

    val suggestedFileName: String
        get() = when (this) {
            StudyDepth -> "studyglow_depth.iwall"
            RainyCafe -> "rainy_cafe_desk.iwall"
            AuroraLabV2 -> "aurora_lab_v2.iwall"
            is CustomPack -> "${sanitizePackId(pack.id)}.iwall"
            StarterTemplate -> "starter_v2_template.iwall"
        }
}

/**
 * Manages importing, validating, storing, listing, deleting, and exporting `.iwall` (v1 & v2) wallpaper packs.
 * All files are stored safely inside app-private storage (`filesDir/iwall_packs/`), requiring zero
 * broad storage permissions.
 *
 * Security guards during ZIP import:
 *  - Allows safe nested asset folders (`images/`, `frames/`, `fonts/`, `audio/`, `shaders/`)
 *  - Rejects path traversal (`../`) and absolute paths
 *  - Enforces generous limits (256 files, 40 MB per file, 150 MB total unpacked)
 *  - Rejects executable files (.dex, .jar, .so, .apk, .sh, .exe, .bat, .cmd, .js)
 *  - Verifies image headers using BitmapFactory `inJustDecodeBounds`
 */
class IwallPackManager(context: Context) {
    private val appContext = context.applicationContext
    private val packsRoot: File = File(appContext.filesDir, PACKS_DIR_NAME).apply { mkdirs() }
    private val shareCacheDir: File = File(appContext.cacheDir, SHARE_DIR_NAME).apply { mkdirs() }

    private val _packsFlow = MutableStateFlow<List<InstalledIwallPack>>(emptyList())
    val packsFlow: StateFlow<List<InstalledIwallPack>> = _packsFlow.asStateFlow()

    init {
        refreshPacks()
    }

    fun refreshPacks(): List<InstalledIwallPack> {
        val loaded = packsRoot.listFiles()
            ?.filter { it.isDirectory }
            ?.mapNotNull { dir -> loadPackFromDir(dir) }
            ?.sortedBy { it.manifest.name.lowercase(Locale.ROOT) }
            ?: emptyList()
        _packsFlow.value = loaded
        return loaded
    }

    fun findPack(packId: String): InstalledIwallPack? {
        if (packId.isBlank()) return null
        return loadPackFromDir(File(packsRoot, sanitizePackId(packId)))
    }

    fun deletePack(packId: String): Boolean {
        val target = File(packsRoot, sanitizePackId(packId))
        val deleted = if (target.exists() && target.canonicalPath.startsWith(packsRoot.canonicalPath)) {
            target.deleteRecursively()
        } else {
            false
        }
        refreshPacks()
        return deleted
    }

    suspend fun installAuroraLabDemo(): IwallImportResult = withContext(Dispatchers.IO) {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            IwallShowcaseGenerator.writeAuroraLabZip(zip)
        }
        importFromStream(baos.toByteArray().inputStream())
    }

    suspend fun importFromUri(uri: Uri): IwallImportResult = withContext(Dispatchers.IO) {
        try {
            val stream = appContext.contentResolver.openInputStream(uri)
                ?: return@withContext IwallImportResult.Error("Could not open the selected file.")
            stream.use { importFromStream(it) }
        } catch (t: Throwable) {
            IwallImportResult.Error(t.message ?: "Failed to read .iwall file.")
        }
    }

    suspend fun importFromStream(inputStream: InputStream): IwallImportResult = withContext(Dispatchers.IO) {
        val tempDir = File(appContext.cacheDir, "iwall_import_${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            val extractedFiles = extractZipSafely(inputStream, tempDir)
            // Find manifest.json either at root or inside a single top-level wrapper folder
            val manifestKey = extractedFiles.keys.firstOrNull { it == IwallManifest.MANIFEST_FILENAME }
                ?: extractedFiles.keys.firstOrNull { it.substringAfterLast('/') == IwallManifest.MANIFEST_FILENAME }
                ?: extractedFiles.keys.firstOrNull { it.substringAfterLast('/').equals(IwallManifest.MANIFEST_FILENAME, true) }
                ?: return@withContext IwallImportResult.Error("Missing manifest.json inside .iwall archive.")

            val prefix = if (manifestKey.contains('/')) manifestKey.substringBeforeLast('/') + "/" else ""
            val manifestFile = extractedFiles[manifestKey]!!
            val manifestJson = manifestFile.readText(Charsets.UTF_8)
            val manifest = IwallManifest.fromJsonString(manifestJson)

            fun resolveExtracted(relPath: String): File? {
                val clean = sanitizeRelativePath(relPath)
                if (clean.isEmpty()) return null
                return extractedFiles[prefix + clean] ?: extractedFiles[clean]
                    ?: extractedFiles.entries.firstOrNull {
                        it.key.equals(prefix + clean, true) || it.key.equals(clean, true)
                    }?.value
            }

            // Verify required v1 legacy background if declared
            if (manifest.layers.background.isNotBlank()) {
                val bgFile = resolveExtracted(manifest.layers.background)
                if (bgFile == null || !isValidImage(bgFile)) {
                    return@withContext IwallImportResult.Error(
                        "Background image \"${manifest.layers.background}\" is missing or unreadable."
                    )
                }
            }

            // Verify all declared v1 + v2 assets (allow optional missing assets only if clearly invalid)
            // Thumbnail and sounds are cosmetic: a missing one must not reject the whole pack
            val optional = buildSet {
                manifest.layers.thumbnail?.let { add(it) }
                addAll(manifest.audio)
                manifest.interactions.forEach { r -> r.actions.forEach { a -> a.sound?.let { add(it) } } }
            }
            val declaredAssets = manifest.collectAllAssetPaths()
                .filterNot { it in optional && resolveExtracted(it) == null }
            for (assetPath in declaredAssets) {
                val f = resolveExtracted(assetPath)
                if (f == null || !f.isFile) {
                    return@withContext IwallImportResult.Error(
                        "Asset \"$assetPath\" listed in manifest.json is missing."
                    )
                }
                val lower = assetPath.lowercase(Locale.ROOT)
                if (lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".bmp")) {
                    if (!isValidImage(f)) {
                        return@withContext IwallImportResult.Error("Image asset \"$assetPath\" is corrupted or unreadable.")
                    }
                }
            }

            val installId = sanitizePackId(manifest.id)
            val finalManifest = manifest.copy(id = installId)
            val destDir = File(packsRoot, installId)
            if (destDir.exists()) {
                destDir.deleteRecursively()
            }
            destDir.mkdirs()

            File(destDir, IwallManifest.MANIFEST_FILENAME).writeText(finalManifest.toPrettyJson(), Charsets.UTF_8)

            // Copy all declared assets preserving their clean relative subdirectory paths
            declaredAssets.forEach { relPath ->
                val src = resolveExtracted(relPath) ?: return@forEach
                val cleanRel = sanitizeRelativePath(relPath)
                if (cleanRel.isNotEmpty()) {
                    val dest = File(destDir, cleanRel)
                    dest.parentFile?.mkdirs()
                    src.copyTo(dest, overwrite = true)
                }
            }

            val installed = InstalledIwallPack(finalManifest, destDir)
            refreshPacks()
            IwallImportResult.Success(installed)
        } catch (t: Throwable) {
            IwallImportResult.Error(t.message ?: "Invalid .iwall package.")
        } finally {
            tempDir.deleteRecursively()
        }
    }

    suspend fun exportToUri(target: IwallExportTarget, uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val out = appContext.contentResolver.openOutputStream(uri)
                ?: error("Could not write to selected location.")
            out.use { writeExportZip(target, it) }
        }
    }

    suspend fun exportToShareFile(target: IwallExportTarget): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(shareCacheDir, target.suggestedFileName)
            FileOutputStream(file).use { writeExportZip(target, it) }
            file
        }
    }

    suspend fun writeDocToUri(uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val out = appContext.contentResolver.openOutputStream(uri)
                ?: error("Could not write documentation file.")
            out.use {
                it.write(IwallDocumentation.MARKDOWN_GUIDE.toByteArray(Charsets.UTF_8))
            }
        }
    }

    suspend fun writeDocToShareFile(): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(shareCacheDir, "IWALL_FORMAT_GUIDE.md")
            file.writeText(IwallDocumentation.MARKDOWN_GUIDE, Charsets.UTF_8)
            file
        }
    }

    private fun writeExportZip(target: IwallExportTarget, outputStream: OutputStream) {
        ZipOutputStream(outputStream.buffered()).use { zip ->
            when (target) {
                IwallExportTarget.StudyDepth -> exportStudyDepth(zip)
                IwallExportTarget.RainyCafe -> exportRainyCafe(zip)
                IwallExportTarget.AuroraLabV2 -> IwallShowcaseGenerator.writeAuroraLabZip(zip)
                is IwallExportTarget.CustomPack -> exportCustomPack(zip, target.pack)
                IwallExportTarget.StarterTemplate -> IwallShowcaseGenerator.writeAuroraLabZip(zip)
            }
        }
    }

    private fun exportStudyDepth(zip: ZipOutputStream) {
        val manifest = IwallManifest.buildStudyDepthManifest()
        putTextEntry(zip, IwallManifest.MANIFEST_FILENAME, manifest.toPrettyJson())
        putRawDrawablePng(zip, "bg.png", R.drawable.study_clean_bg)
        putRawDrawablePng(zip, "fg_on.png", R.drawable.study_lamp_on)
        putRawDrawablePng(zip, "fg_off.png", R.drawable.study_lamp_off)
        putRawDrawablePng(zip, "fg_mask.png", R.drawable.study_depth_mask)
        putTextEntry(zip, "README_IWALL.md", IwallDocumentation.SHORT_README)
    }

    private fun exportRainyCafe(zip: ZipOutputStream) {
        val manifest = IwallManifest.buildRainyCafeManifest()
        putTextEntry(zip, IwallManifest.MANIFEST_FILENAME, manifest.toPrettyJson())
        val assets = RainyCafeAssets(appContext)
        try {
            val w = assets.roomOnBitmap.width
            val h = assets.roomOnBitmap.height
            val bg = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            android.graphics.Canvas(bg).drawBitmap(
                assets.cityBitmap,
                null,
                android.graphics.RectF(-0.145f * w, -0.145f * h, 1.035f * w, 1.035f * h),
                android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG),
            )
            putBitmapPng(zip, "bg.png", bg)
            bg.recycle()
            putBitmapPng(zip, "fg_on.png", assets.roomOnBitmap)
            putBitmapPng(zip, "fg_off.png", assets.roomOffBitmap)
        } finally {
            assets.release()
        }
        putTextEntry(zip, "README_IWALL.md", IwallDocumentation.SHORT_README)
    }

    private fun exportCustomPack(zip: ZipOutputStream, pack: InstalledIwallPack) {
        putTextEntry(zip, IwallManifest.MANIFEST_FILENAME, pack.manifest.toPrettyJson())
        val assets = pack.manifest.collectAllAssetPaths()
        assets.forEach { relPath ->
            val f = pack.resolveAsset(relPath)
            if (f != null && f.isFile) {
                zip.putNextEntry(ZipEntry(relPath))
                FileInputStream(f).use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        putTextEntry(zip, "README_IWALL.md", IwallDocumentation.SHORT_README)
    }

    private fun putTextEntry(zip: ZipOutputStream, name: String, content: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun putRawDrawablePng(zip: ZipOutputStream, name: String, resId: Int) {
        zip.putNextEntry(ZipEntry(name))
        appContext.resources.openRawResource(resId).use { it.copyTo(zip) }
        zip.closeEntry()
    }

    private fun putBitmapPng(zip: ZipOutputStream, name: String, bitmap: Bitmap) {
        zip.putNextEntry(ZipEntry(name))
        val baos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 95, baos)
        zip.write(baos.toByteArray())
        zip.closeEntry()
    }

    private fun extractZipSafely(inputStream: InputStream, destDir: File): Map<String, File> {
        val canonicalDest = destDir.canonicalPath + File.separator
        val extracted = linkedMapOf<String, File>()
        val buffer = ByteArray(8192)
        var entryCount = 0
        var totalBytes = 0L

        ZipInputStream(inputStream.buffered()).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                if (entry.isDirectory) {
                    zis.closeEntry()
                    continue
                }
                entryCount++
                require(entryCount <= MAX_ENTRY_COUNT) {
                    "Too many files inside .iwall archive (max $MAX_ENTRY_COUNT)."
                }

                val normalizedEntryName = entry.name.replace('\\', '/')
                require(!normalizedEntryName.contains("..")) {
                    "Unsafe path detected inside .iwall archive."
                }
                val baseName = normalizedEntryName.substringAfterLast('/')
                val lower = baseName.lowercase(Locale.ROOT)
                if (baseName.isEmpty() || baseName.startsWith(".") || normalizedEntryName.lowercase(Locale.ROOT).contains("__macosx/")) {
                    zis.closeEntry()
                    continue
                }
                require(FORBIDDEN_EXTENSIONS.none { lower.endsWith(it) }) {
                    "Executable file \"$baseName\" is not allowed inside .iwall archives."
                }

                val safeRelPath = sanitizeRelativePath(normalizedEntryName)
                if (safeRelPath.isEmpty()) {
                    zis.closeEntry()
                    continue
                }

                val outFile = File(destDir, safeRelPath)
                require(outFile.canonicalPath.startsWith(canonicalDest)) {
                    "Path traversal blocked inside .iwall archive."
                }
                outFile.parentFile?.mkdirs()

                var entryBytes = 0L
                FileOutputStream(outFile).use { fos ->
                    while (true) {
                        val read = zis.read(buffer)
                        if (read <= 0) break
                        entryBytes += read
                        totalBytes += read
                        require(entryBytes <= MAX_ENTRY_BYTES) {
                            "File \"$safeRelPath\" exceeds the ${MAX_ENTRY_BYTES / (1024 * 1024)} MB limit."
                        }
                        require(totalBytes <= MAX_TOTAL_BYTES) {
                            ".iwall archive exceeds the ${MAX_TOTAL_BYTES / (1024 * 1024)} MB unpacked limit."
                        }
                        fos.write(buffer, 0, read)
                    }
                }
                extracted[safeRelPath] = outFile
                zis.closeEntry()
            }
        }
        return extracted
    }

    private fun isValidImage(file: File): Boolean {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        return opts.outWidth in 1..8192 && opts.outHeight in 1..8192
    }

    private fun loadPackFromDir(dir: File): InstalledIwallPack? {
        val manifestFile = File(dir, IwallManifest.MANIFEST_FILENAME)
        if (!manifestFile.isFile) return null
        return try {
            val manifest = IwallManifest.fromJsonString(manifestFile.readText(Charsets.UTF_8))
            val pack = InstalledIwallPack(manifest, dir)
            val hasV1 = manifest.layers.background.isNotBlank() && pack.backgroundFile.isFile
            val hasV2 = manifest.sceneLayers.isNotEmpty()
            if (!hasV1 && !hasV2) null else pack
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        const val PACKS_DIR_NAME = "iwall_packs"
        const val SHARE_DIR_NAME = "iwall_exports"
        private const val MAX_ENTRY_COUNT = 256
        private const val MAX_ENTRY_BYTES = 40L * 1024L * 1024L
        private const val MAX_TOTAL_BYTES = 150L * 1024L * 1024L
        private val FORBIDDEN_EXTENSIONS = listOf(".dex", ".jar", ".so", ".apk", ".sh", ".exe", ".bat", ".cmd", ".js")
    }
}
