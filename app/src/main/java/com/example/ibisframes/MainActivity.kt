package com.example.ibisframes

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.ViewGroup
import android.widget.*
import androidx.core.content.FileProvider
import java.io.BufferedInputStream
import java.io.File
import java.util.zip.ZipInputStream

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var list: TextView
    private lateinit var shareButton: Button
    private lateinit var galleryButton: Button
    private lateinit var ibisButton: Button
    private val frames = mutableListOf<File>()
    private val extensions = setOf("png", "jpg", "jpeg", "webp", "bmp", "gif")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 40, 32, 32)
            setBackgroundColor(0xFF0A0A0A.toInt())
        }
        fun label(value: String, size: Float, color: Int) = TextView(this).apply {
            text = value; textSize = size; setTextColor(color)
        }
        root.addView(label("IBIS FRAMES", 12f, 0xFF888888.toInt()))
        root.addView(label("ZIP → кадры", 30f, 0xFFFFFFFF.toInt()).apply {
            setPadding(0, 20, 0, 10)
        })
        root.addView(label(
            "Распаковывает изображения, сохраняет прозрачность и исходное разрешение, сортирует кадры по номерам.",
            15f, 0xFFAAAAAA.toInt()
        ))
        root.addView(Button(this).apply {
            text = "Выбрать ZIP"
            setOnClickListener {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    putExtra(Intent.EXTRA_MIME_TYPES, arrayOf(
                        "application/zip", "application/x-zip-compressed", "application/octet-stream"
                    ))
                }
                startActivityForResult(intent, 100)
            }
        })
        status = label("Архив ещё не выбран", 13f, 0xFFAAAAAA.toInt()).apply {
            setPadding(0, 18, 0, 10)
        }
        root.addView(status)
        list = label("Список кадров появится здесь.", 12f, 0xFFCCCCCC.toInt())
        root.addView(ScrollView(this).apply {
            addView(list)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        })
        galleryButton = Button(this).apply {
            text = "Сохранить кадры в галерею"
            isEnabled = false
            setOnClickListener { saveToGallery() }
        }
        root.addView(galleryButton)
        shareButton = Button(this).apply {
            text = "Передать кадры в ibisPaint"
            isEnabled = false
            setOnClickListener { shareFrames() }
        }
        root.addView(shareButton)
        ibisButton = Button(this).apply {
            text = "Открыть ibisPaint X"
            isEnabled = false
            setOnClickListener { openIbis() }
        }
        root.addView(ibisButton)
        root.addView(label(
            "ВАЖНО ПРО 60 FPS\n" +
            "Приложение сохраняет каждый исходный кадр без изменения частоты и качества. " +
            "Частоту анимации нужно выставить в самом ibisPaint при создании Animation Canvas. " +
            "Если выбрать 60 FPS, один кадр ZIP будет соответствовать одному кадру анимации.\n\n" +
            "Ограничение ibisPaint: внешнее приложение не может приказать ему создать анимацию " +
            "и заполнить таймлайн. Передача нескольких картинок сработает только если ваша " +
            "версия ibisPaint принимает такой тип Android-передачи. Иначе кадры будут доступны " +
            "в галерее для ручного добавления.",
            12f, 0xFF777777.toInt()
        ).apply { setPadding(0, 20, 0, 0) })
        setContentView(root)
    }


    @Deprecated("Deprecated in Android API")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == 100 && resultCode == Activity.RESULT_OK) {
            val uri = data?.data ?: return

            Thread {
                try {
                    extractZip(uri)
                } catch (e: Exception) {
                    val details = "${e.javaClass.simpleName}: ${e.message ?: "Неизвестная ошибка"}"

                    runOnUiThread {
                        status.text = "Ошибка ZIP:\n$details"
                    }
                }
            }.start()
        }
    }


    private fun naturalCompare(a: String, b: String): Int {
        val rx = Regex("\\d+|\\D+")
        val aa = rx.findAll(a.lowercase()).map { it.value }.toList()
        val bb = rx.findAll(b.lowercase()).map { it.value }.toList()
        for (i in 0 until minOf(aa.size, bb.size)) {
            val x = aa[i]; val y = bb[i]
            val xn = x.toLongOrNull(); val yn = y.toLongOrNull()
            val cmp = if (xn != null && yn != null) xn.compareTo(yn) else x.compareTo(y)
            if (cmp != 0) return cmp
        }
        return aa.size.compareTo(bb.size)
    }

    private fun extractZip(uri: Uri) {
        val outDir = File(cacheDir, "frames").apply { deleteRecursively(); mkdirs() }
        val found = mutableListOf<Pair<String, File>>()
        contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Не удалось открыть ZIP" }
            ZipInputStream(BufferedInputStream(input)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val path = entry.name.replace("\\", "/")
                        val base = path.substringAfterLast("/")
                        val ext = base.substringAfterLast('.', "").lowercase()
                        if (ext in extensions && !path.split("/").any { it == ".." }) {
                            if (found.size >= 2000) throw IllegalArgumentException("Лимит — 2000 изображений")
                            val target = File(outDir, "frame_${found.size.toString().padStart(5, '0')}.$ext")
                            target.outputStream().use { out -> zip.copyTo(out) }
                            found.add(path to target)
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        }
        val ordered = found.sortedWith { a, b -> naturalCompare(a.first, b.first) }
        frames.clear()
        ordered.forEachIndexed { index, pair ->
            val ext = pair.second.extension
            val renamed = File(outDir, "frame_${(index + 1).toString().padStart(5, '0')}.$ext")
            if (pair.second != renamed) pair.second.renameTo(renamed)
            frames.add(renamed)
        }
        runOnUiThread {
            status.text = "Готово: ${frames.size} кадров. Исходные файлы не перекодировались."
            list.text = frames.take(80).joinToString("\n") { it.name } +
                if (frames.size > 80) "\n… и ещё ${frames.size - 80}" else ""
            galleryButton.isEnabled = frames.isNotEmpty()
            shareButton.isEnabled = frames.isNotEmpty()
            ibisButton.isEnabled = true
        }
    }

    private fun mime(file: File): String = when (file.extension.lowercase()) {
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "bmp" -> "image/bmp"
        else -> "application/octet-stream"
    }

    private fun saveToGallery() {
        Thread {
            var saved = 0
            try {
                frames.forEachIndexed { index, file ->
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
                        put(MediaStore.Images.Media.MIME_TYPE, mime(file))
                        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/IbisFrames")
                    }
                    val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                        ?: throw IllegalStateException("Не удалось создать файл в галерее")
                    contentResolver.openOutputStream(uri).use { out ->
                        requireNotNull(out)
                        file.inputStream().use { it.copyTo(out) }
                    }
                    saved++
                    if (index % 10 == 0) runOnUiThread {
                        status.text = "Сохранение в галерею: ${index + 1}/${frames.size}"
                    }
                }
                runOnUiThread { status.text = "Сохранено в Pictures/IbisFrames: $saved кадров." }
            } catch (e: Exception) {
                runOnUiThread { status.text = "Ошибка сохранения: ${e.message}" }
            }
        }.start()
    }

    private fun shareFrames() {
        if (frames.isEmpty()) return
        try {
            val uris = ArrayList<Uri>()
            frames.forEach { file ->
                uris.add(FileProvider.getUriForFile(this, "$packageName.provider", file))
            }
            val clip = android.content.ClipData.newUri(contentResolver, "Ibis animation frames", uris.first())
            uris.drop(1).forEach { clip.addItem(android.content.ClipData.Item(it)) }
            val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "image/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                clipData = clip
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Выбрать ibisPaint, если он доступен"))
            status.text = "Выбери ibisPaint в меню, если он предлагает импорт нескольких изображений."
        } catch (e: Exception) {
            status.text = "Не удалось открыть меню передачи: ${e.message}"
        }
    }

    private fun openIbis() {
        val launch = packageManager.getLaunchIntentForPackage("jp.ne.ibis.ibispaintx.app")
            ?: packageManager.getLaunchIntentForPackage("jp.ne.ibis.ibispaint.app")
        if (launch != null) startActivity(launch)
        else Toast.makeText(this, "ibisPaint X не найден на устройстве.", Toast.LENGTH_LONG).show()
    }
}
