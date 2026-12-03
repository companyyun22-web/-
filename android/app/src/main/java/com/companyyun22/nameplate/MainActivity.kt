package com.companyyun22.nameplate

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

/**
 * 앱 안에 넣은 index.html(현장 명판 사진)을 WebView로 띄운다.
 *
 * 웹앱과 다른 점은 두 가지뿐이다.
 *  1) 사진 찍기/앨범에서 고르기: onShowFileChooser에서 카메라 앱·갤러리 선택기로 넘기고 결과 Uri를 돌려준다.
 *  2) 사진 저장: window.AndroidNative.saveImage(base64, 파일명)을 받아 MediaStore에 넣어 갤러리에 바로 저장한다.
 */
class MainActivity : ComponentActivity() {

    private lateinit var webView: WebView
    private val io = Executors.newSingleThreadExecutor()

    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var cameraOutput: File? = null
    private var cameraUri: Uri? = null
    private var pendingSave: Pair<String, String>? = null

    /** 카메라 앱 / 갤러리 선택기 결과 */
    private val fileChooser =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val cb = filePathCallback
            filePathCallback = null

            val uris = ArrayList<Uri>()
            if (result.resultCode == RESULT_OK) {
                val data = result.data
                data?.clipData?.let { clip ->
                    for (i in 0 until clip.itemCount) {
                        clip.getItemAt(i)?.uri?.let { uris.add(it) }
                    }
                }
                data?.data?.let { if (!uris.contains(it)) uris.add(it) }
                // 카메라 앱은 data 없이 EXTRA_OUTPUT 파일만 채우고 돌아오는 경우가 많다
                if (uris.isEmpty()) {
                    val f = cameraOutput
                    val u = cameraUri
                    if (f != null && u != null && f.exists() && f.length() > 0L) uris.add(u)
                }
            }
            cameraOutput = null
            cameraUri = null
            cb?.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
        }

    /** 안드로이드 9 이하에서 Pictures 폴더에 쓰기 위한 권한 요청 결과 */
    private val storagePermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val job = pendingSave
            pendingSave = null
            if (granted && job != null) {
                io.execute { writeImage(job.first, job.second) }
            } else {
                finishSave(false, "저장 권한이 없습니다")
            }
        }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        webView = WebView(this)
        webView.setBackgroundColor(Color.WHITE)
        setContentView(
            webView,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            useWideViewPort = true
            loadWithOverviewMode = false
            builtInZoomControls = false
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = false
            textZoom = 100
        }

        webView.addJavascriptInterface(Bridge(), "AndroidNative")
        webView.webViewClient = WebViewClient()
        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                view: WebView?,
                callback: ValueCallback<Array<Uri>>?,
                params: FileChooserParams?
            ): Boolean {
                filePathCallback?.onReceiveValue(null)
                filePathCallback = callback

                val accept = params?.acceptTypes?.filter { it.isNotBlank() } ?: emptyList()
                val wantsImage = accept.isEmpty() || accept.any { it.startsWith("image/") }
                val wantsCamera = wantsImage && params?.isCaptureEnabled == true

                var intent: Intent? = if (wantsCamera) cameraIntent() else galleryIntent(accept)
                if (intent == null) intent = galleryIntent(accept)
                if (intent == null) {
                    filePathCallback = null
                    callback?.onReceiveValue(null)
                    toast("사진을 열 수 있는 앱을 찾지 못했습니다")
                    return true
                }
                return try {
                    fileChooser.launch(intent)
                    true
                } catch (t: Throwable) {
                    filePathCallback = null
                    callback?.onReceiveValue(null)
                    toast("사진을 열지 못했습니다: " + (t.message ?: "알 수 없는 오류"))
                    true
                }
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) webView.goBack() else finish()
            }
        })

        webView.loadUrl("file:///android_asset/index.html")
    }

    override fun onDestroy() {
        webView.loadUrl("about:blank")
        webView.destroy()
        io.shutdown()
        super.onDestroy()
    }

    /* ---------------- 사진 찍기 / 앨범 ---------------- */

    private fun cameraIntent(): Intent? {
        val handler = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
        if (handler.resolveActivity(packageManager) == null) return null
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) return null
        return try {
            val dir = File(cacheDir, "camera").apply { mkdirs() }
            val file = File(dir, "shot_" + System.currentTimeMillis() + ".jpg")
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            cameraOutput = file
            cameraUri = uri
            handler.apply {
                putExtra(MediaStore.EXTRA_OUTPUT, uri)
                clipData = ClipData.newRawUri("", uri)
                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } catch (t: Throwable) {
            cameraOutput = null
            cameraUri = null
            null
        }
    }

    private fun galleryIntent(accept: List<String>): Intent? {
        val intent = when {
            accept.isEmpty() -> Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
            accept.size == 1 -> Intent(Intent.ACTION_GET_CONTENT).setType(accept[0])
            else -> Intent(Intent.ACTION_GET_CONTENT)
                .setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, accept.toTypedArray())
        }
        intent.addCategory(Intent.CATEGORY_OPENABLE)
        return intent
    }

    /* ---------------- 갤러리 저장 (JS 다리) ---------------- */

    inner class Bridge {
        /** window.AndroidNative.saveImage(base64, "20261204_현장_작업.jpg") */
        @JavascriptInterface
        fun saveImage(base64: String, fileName: String) {
            if (needsLegacyStoragePermission()) {
                pendingSave = base64 to fileName
                runOnUiThread {
                    try {
                        storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    } catch (t: Throwable) {
                        pendingSave = null
                        finishSave(false, "저장 권한을 요청하지 못했습니다")
                    }
                }
                return
            }
            io.execute { writeImage(base64, fileName) }
        }
    }

    private fun needsLegacyStoragePermission(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return false
        return ContextCompat.checkSelfPermission(
            this, Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) != PackageManager.PERMISSION_GRANTED
    }

    private fun writeImage(base64: String, fileName: String) {
        try {
            val raw = base64.substringAfter(",", base64).trim()
            val bytes = Base64.decode(raw, Base64.DEFAULT)
            if (bytes.isEmpty()) throw IllegalStateException("사진 데이터가 비어 있습니다")
            val name = safeName(fileName)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/현장명판")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("갤러리에 넣을 자리를 만들지 못했습니다")
                try {
                    val out = resolver.openOutputStream(uri)
                        ?: throw IllegalStateException("갤러리 파일을 열지 못했습니다")
                    out.use { it.write(bytes) }
                    val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                    resolver.update(uri, done, null, null)
                } catch (t: Throwable) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw t
                }
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "현장명판"
                )
                if (!dir.exists() && !dir.mkdirs()) {
                    throw IllegalStateException("Pictures/현장명판 폴더를 만들지 못했습니다")
                }
                val file = uniqueFile(dir, name)
                FileOutputStream(file).use { it.write(bytes) }
                MediaScannerConnection.scanFile(
                    this, arrayOf(file.absolutePath), arrayOf("image/jpeg"), null
                )
            }
            finishSave(true, "")
        } catch (t: Throwable) {
            finishSave(false, t.message ?: "저장하지 못했습니다")
        }
    }

    private fun uniqueFile(dir: File, name: String): File {
        val base = name.substringBeforeLast(".")
        val ext = name.substringAfterLast(".", "jpg")
        var f = File(dir, "$base.$ext")
        var n = 2
        while (f.exists()) {
            f = File(dir, "${base}_$n.$ext")
            n++
        }
        return f
    }

    private fun safeName(name: String): String {
        var n = name.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "_").trim()
        if (n.isEmpty()) n = "현장사진"
        if (!n.lowercase().endsWith(".jpg") && !n.lowercase().endsWith(".jpeg")) n += ".jpg"
        if (n.length > 120) {
            n = n.substring(0, 116) + ".jpg"
        }
        return n
    }

    private fun finishSave(ok: Boolean, message: String) {
        runOnUiThread {
            val js = "window.onNativeSave && window.onNativeSave($ok, ${JSONObject.quote(message)});"
            runCatching { webView.evaluateJavascript(js, null) }
        }
    }

    private fun toast(message: String) {
        runOnUiThread {
            Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
        }
    }
}
