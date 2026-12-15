package com.cinm.enhance

import android.app.Activity
import android.content.Intent
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.io.IOException
import java.util.Locale

class MainActivity : Activity() {
    companion object {
        private const val REQUEST_VIDEO = 1001
        init { System.loadLibrary("cinm_native") }
    }

    private external fun nativeGetEngineStatus(): String
    private lateinit var infoView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 36, 28, 28)
        }
        root.addView(TextView(this).apply {
            text = "CINM Enhance"
            textSize = 26f
        })
        root.addView(TextView(this).apply {
            text = "Traditional video analysis • On-device"
            textSize = 14f
            setPadding(0, 8, 0, 24)
        })
        root.addView(Button(this).apply {
            text = "اختيار فيديو"
            setOnClickListener { openVideoPicker() }
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        infoView = TextView(this).apply {
            text = "لم يتم اختيار فيديو بعد.\n\n" + nativeGetEngineStatus()
            textSize = 16f
            setPadding(0, 24, 0, 0)
        }
        root.addView(infoView)
        setContentView(root)
    }

    private fun openVideoPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "video/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, REQUEST_VIDEO)
    }

    @Deprecated("Activity Result API will be introduced in a later UI milestone.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_VIDEO || resultCode != RESULT_OK) return
        val uri = data?.data ?: return

        try {
            contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: SecurityException) {
            // Some document providers grant temporary read permission only.
        }
        inspectVideo(uri)
    }

    private fun inspectVideo(uri: Uri) {
        infoView.text = "جارٍ قراءة معلومات الفيديو..."
        try {
            val extractor = MediaExtractor()
            extractor.setDataSource(this, uri, null)

            var videoFormat: MediaFormat? = null
            for (index in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(index)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/")) {
                    videoFormat = format
                    break
                }
            }
            extractor.release()

            val format = videoFormat
            if (format == null) {
                infoView.text = "لم يتم العثور على مسار فيديو صالح."
                return
            }

            val mime = format.getString(MediaFormat.KEY_MIME) ?: "غير معروف"
            val width = format.getIntegerOrDefault(MediaFormat.KEY_WIDTH)
            val height = format.getIntegerOrDefault(MediaFormat.KEY_HEIGHT)
            val durationUs = format.getLongOrDefault(MediaFormat.KEY_DURATION)
            val durationSeconds = durationUs / 1_000_000.0
            val frameRate = format.getIntegerOrDefault(MediaFormat.KEY_FRAME_RATE)
            val bitrate = format.getIntegerOrDefault(MediaFormat.KEY_BIT_RATE)

            infoView.text = buildString {
                appendLine("تم استيراد الفيديو بنجاح")
                appendLine()
                appendLine("الدقة: " + width + " × " + height)
                appendLine("المدة: " + String.format(Locale.US, "%.2f", durationSeconds) + " ثانية")
                appendLine("FPS: " + if (frameRate > 0) frameRate.toString() else "غير متوفر")
                appendLine("Codec: " + mime)
                appendLine("Bitrate: " + if (bitrate > 0) (bitrate / 1000).toString() + " kbps" else "غير متوفر")
                appendLine()
                appendLine("الخطوة التالية: فك الفريمات وتحليل ضبابية الحركة.")
            }
        } catch (error: IOException) {
            infoView.text = "تعذر قراءة الفيديو: " + (error.localizedMessage ?: "خطأ في الملف")
        } catch (error: Exception) {
            infoView.text = "خطأ أثناء تحليل الفيديو: " + (error.localizedMessage ?: error.javaClass.simpleName)
        }
    }

    private fun MediaFormat.getIntegerOrDefault(key: String): Int =
        if (containsKey(key)) getInteger(key) else 0

    private fun MediaFormat.getLongOrDefault(key: String): Long =
        if (containsKey(key)) getLong(key) else 0L
}
