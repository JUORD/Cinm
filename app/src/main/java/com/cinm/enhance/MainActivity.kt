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
    private lateinit var decodeButton: Button
    private var selectedVideoUri: Uri? = null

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
        decodeButton = Button(this).apply {
            text = "فك أول 5 فريمات"
            isEnabled = false
            setOnClickListener { decodeSelectedVideo() }
        }
        root.addView(decodeButton, LinearLayout.LayoutParams(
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
        selectedVideoUri = uri
        decodeButton.isEnabled = true
        inspectVideo(uri)
    }

    private fun inspectVideo(uri: Uri) {
        infoView.text = "جارٍ قراءة معلومات الفيديو..."
        try {
            val extractor = MediaExtractor()
            var videoFormat: MediaFormat? = null
            try {
                extractor.setDataSource(this, uri, null)
                for (index in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(index)
                    val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("video/")) {
                        videoFormat = format
                        break
                    }
                }
            } finally {
                extractor.release()
            }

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
                appendLine("اضغط «فك أول 5 فريمات» لاختبار فك الفيديو فعلياً.")
            }
        } catch (error: IOException) {
            infoView.text = "تعذر قراءة الفيديو: " + (error.localizedMessage ?: "خطأ في الملف")
        } catch (error: Exception) {
            infoView.text = "خطأ أثناء تحليل الفيديو: " + (error.localizedMessage ?: error.javaClass.simpleName)
        }
    }

    private fun decodeSelectedVideo() {
        val uri = selectedVideoUri ?: return
        decodeButton.isEnabled = false
        infoView.text = "جارٍ فك الفريمات باستخدام MediaCodec..."
        Thread {
            try {
                val report = MediaCodecFrameDecoder(this).decodeSample(uri, 5)
                val result = buildString {
                    appendLine("نجح فك الفيديو")
                    appendLine("Decoder: " + report.decoderName)
                    appendLine("Codec: " + report.mime)
                    appendLine("الفريمات المستخرجة: " + report.frames.size)
                    appendLine()
                    report.frames.forEachIndexed { index, frame ->
                        appendLine(
                            "F${index + 1}: ${frame.width}×${frame.height} | " +
                                "${frame.presentationTimeUs} µs"
                        )
                        appendLine(
                            "  Mean Y: " + String.format(Locale.US, "%.1f", frame.meanLuma) +
                                " | Laplacian variance: " +
                                String.format(Locale.US, "%.2f", frame.laplacianVariance) +
                                " | Mean gradient: " +
                                String.format(Locale.US, "%.2f", frame.meanGradient)
                        )
                        if (frame.motionMagnitude != null) {
                            appendLine(
                                "  Motion estimate: dx=" +
                                    String.format(Locale.US, "%.2f", frame.motionDx ?: 0.0) +
                                    ", dy=" +
                                    String.format(Locale.US, "%.2f", frame.motionDy ?: 0.0) +
                                    ", magnitude=" +
                                    String.format(Locale.US, "%.2f", frame.motionMagnitude ?: 0.0) +
                                    ", matching error=" +
                                    String.format(Locale.US, "%.1f", frame.motionSad ?: 0.0) +
                                    ", confidence=" +
                                    String.format(
                                        Locale.US, "%.0f%%",
                                        (frame.motionConfidence ?: 0.0) * 100.0
                                    ) +
                                    ", valid blocks=" + (frame.motionValidBlocks ?: 0)
                            )
                        } else {
                            appendLine("  Motion estimate: يحتاج فريماً سابقاً للمقارنة.")
                        }
                        frame.blurAssessment?.let { blur ->
                            appendLine(
                                "  Blur analysis: " + when (blur.classification) {
                                    BlurSignalClass.MOTION_BLUR_CANDIDATE -> "مرشح لضبابية الحركة"
                                    BlurSignalClass.SOFT_IMAGE_NO_MOTION_EVIDENCE -> "صورة ناعمة/خارج التركيز دون دليل حركة كافٍ"
                                    BlurSignalClass.INSUFFICIENT_EVIDENCE -> "أدلة غير كافية للتصنيف"
                                } + " | heuristic score=" + blur.heuristicScore + "/100"
                            )
                            appendLine(
                                "  Edge coherence=" +
                                    String.format(Locale.US, "%.2f", blur.edgeCoherence) +
                                    " | edge density=" +
                                    String.format(Locale.US, "%.1f%%", blur.edgeDensityPercent)
                            )
                        }

                        frame.directionalBlur?.let { estimate ->
                            appendLine(
                                "  Directional blur: " + when (estimate.classification) {
                                    BlurKernelClass.DIRECTIONAL_MOTION_CANDIDATE -> "ضبابية اتجاهية محتملة"
                                    BlurKernelClass.APPROXIMATELY_ISOTROPIC_SOFTENING -> "تمويه متقارب الاتجاهات"
                                    BlurKernelClass.INSUFFICIENT_EDGE_EVIDENCE -> "أدلة الحواف غير كافية"
                                }
                            )
                            estimate.directionDegrees?.let { angle ->
                                appendLine(
                                    "  Kernel direction estimate: " +
                                        String.format(Locale.US, "%.1f°", angle) +
                                        " | excess spread: " +
                                        String.format(
                                            Locale.US, "%.2f px",
                                            estimate.estimatedLengthPixels ?: 0.0
                                        ) +
                                        " | anisotropy: " +
                                        String.format(
                                            Locale.US, "%.2f",
                                            estimate.anisotropyRatio ?: 0.0
                                        )
                                )
                            }
                            appendLine(
                                "  Edge samples: dominant=" + estimate.dominantEdgeSamples +
                                    ", orthogonal=" + estimate.orthogonalEdgeSamples
                            )
                        }
                        frame.denseFlow?.let { flow ->
                            appendLine(
                                "  Farneback dense flow: median dx=" +
                                    String.format(Locale.US, "%.2f", flow.medianDx) +
                                    ", dy=" + String.format(Locale.US, "%.2f", flow.medianDy) +
                                    ", median magnitude=" +
                                    String.format(Locale.US, "%.2f", flow.medianMagnitude)
                            )
                            appendLine(
                                "  High-motion pixels=" +
                                    String.format(Locale.US, "%.1f%%", flow.highMotionPercent) +
                                    ", forward/backward consistency=" +
                                    String.format(Locale.US, "%.1f%%", flow.consistencyPercent) +
                                    ", valid pixels=" + flow.validPixels
                            )
                        }
                    }
                    appendLine()
                    appendLine(
                        if (report.reachedEndOfStream) "وصل المفكك إلى نهاية الفيديو."
                        else "توقف الاختبار بعد أخذ عينة الفريمات المطلوبة."
                    )
                    appendLine(
                        "ملاحظة: يعرض التطبيق Block Matching وFarneback كقياسين مستقلين. " +
                            "غياب نتيجة Farneback يعني أن OpenCV لم يوفر نتيجة صالحة لهذا الزوج من الفريمات."
                    )
                }
                runOnUiThread { infoView.text = result }
            } catch (error: Exception) {
                runOnUiThread {
                    infoView.text = "فشل فك الفريمات: " +
                        (error.localizedMessage ?: error.javaClass.simpleName)
                }
            } finally {
                runOnUiThread { decodeButton.isEnabled = selectedVideoUri != null }
            }
        }.apply { name = "CINM-FrameDecode" }.start()
    }

    private fun MediaFormat.getIntegerOrDefault(key: String): Int =
        if (containsKey(key)) getInteger(key) else 0

    private fun MediaFormat.getLongOrDefault(key: String): Long =
        if (containsKey(key)) getLong(key) else 0L
}
