package com.martcalc.unitprice

import android.Manifest
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import org.json.JSONObject
import java.io.File

/**
 * 마트 단위가격 계산기 - WebView 껍데기 + 온디바이스 OCR(Google ML Kit 한국어)
 *
 * 웹 페이지(assets/www/index.html)의 "📷 가격표 스캔" 버튼이 window.AndroidOcr.pickImage(idx)를
 * 호출하면 카메라/갤러리 선택창을 띄우고, 인식된 전체 텍스트를
 * window.onOcrResult(idx, rawText, error) 로 돌려줍니다.
 */
class MainActivity : ComponentActivity() {

    private lateinit var webView: WebView

    private val recognizer: TextRecognizer by lazy {
        TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
    }

    private var pendingIndex: Int = 0
    private var pendingPhotoUri: Uri? = null

    private val cameraLauncher =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
            val uri = pendingPhotoUri
            if (saved && uri != null) {
                runOcr(pendingIndex, uri)
            } else {
                deliverOcr(pendingIndex, null, "사진 촬영을 취소했습니다")
            }
        }

    private val galleryLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) {
                runOcr(pendingIndex, uri)
            } else {
                deliverOcr(pendingIndex, null, "이미지를 선택하지 않았습니다")
            }
        }

    private val cameraPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                launchCamera()
            } else {
                toast("카메라 권한이 없어 촬영할 수 없습니다. 갤러리를 이용해 주세요.")
                deliverOcr(pendingIndex, null, "카메라 권한이 필요합니다")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val root = findViewById<android.view.View>(R.id.root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        webView = findViewById(R.id.webview)
        setupWebView()
        webView.loadUrl("file:///android_asset/www/index.html")
    }

    private fun setupWebView() {
        val settings: WebSettings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = true
        settings.allowContentAccess = true
        settings.textZoom = 100
        settings.mediaPlaybackRequiresUserGesture = false
        settings.cacheMode = WebSettings.LOAD_DEFAULT

        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)

        webView.addJavascriptInterface(OcrBridge(), "AndroidOcr")

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                val url = request.url.toString()
                // 앱 안에서는 assets 페이지에만 머무릅니다.
                return !url.startsWith("file:///android_asset/")
            }
        }
    }

    /** 웹 → 네이티브 다리 */
    private inner class OcrBridge {
        @JavascriptInterface
        fun pickImage(idx: Int) {
            runOnUiThread { startPick(idx) }
        }

        @JavascriptInterface
        fun isAvailable(): Boolean = true
    }

    private fun startPick(idx: Int) {
        pendingIndex = idx
        val items = arrayOf("카메라로 촬영", "갤러리에서 선택")
        AlertDialog.Builder(this)
            .setTitle("가격표 가져오기")
            .setItems(items) { _, which ->
                if (which == 0) requestCamera() else openGallery()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun requestCamera() {
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) launchCamera() else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }

    private fun launchCamera() {
        try {
            val dir = File(cacheDir, "ocr_images").apply { mkdirs() }
            val photoFile = File.createTempFile("price_tag_", ".jpg", dir)
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", photoFile)
            pendingPhotoUri = uri
            cameraLauncher.launch(uri)
        } catch (e: ActivityNotFoundException) {
            toast("이 기기에서 카메라 앱을 찾지 못했습니다.")
            deliverOcr(pendingIndex, null, "카메라 앱을 찾지 못했습니다")
        } catch (e: Exception) {
            Log.e(TAG, "camera launch failed", e)
            toast("카메라를 열지 못했습니다.")
            deliverOcr(pendingIndex, null, "카메라를 열지 못했습니다")
        }
    }

    private fun openGallery() {
        try {
            galleryLauncher.launch("image/*")
        } catch (e: Exception) {
            Log.e(TAG, "gallery launch failed", e)
            toast("갤러리를 열지 못했습니다.")
            deliverOcr(pendingIndex, null, "갤러리를 열지 못했습니다")
        }
    }

    private fun runOcr(idx: Int, uri: Uri) {
        toast("가격표 글자를 읽는 중…")
        try {
            val image = InputImage.fromFilePath(this, uri)
            recognizer.process(image)
                .addOnSuccessListener { result ->
                    deliverOcr(idx, result.text, null)
                }
                .addOnFailureListener { e ->
                    Log.e(TAG, "ocr failed", e)
                    deliverOcr(idx, null, e.localizedMessage ?: "OCR 인식에 실패했습니다")
                }
        } catch (e: Exception) {
            Log.e(TAG, "image load failed", e)
            deliverOcr(idx, null, e.localizedMessage ?: "이미지를 읽지 못했습니다")
        }
    }

    /** 인식 결과를 JS 콜백으로 전달 */
    private fun deliverOcr(idx: Int, text: String?, error: String?) {
        val textArg = if (text != null) JSONObject.quote(text) else "null"
        val errorArg = if (error != null) JSONObject.quote(error) else "null"
        val js = "window.onOcrResult && window.onOcrResult($idx, $textArg, $errorArg);"
        runOnUiThread {
            if (::webView.isInitialized) {
                webView.evaluateJavascript(js, null)
            }
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        try {
            recognizer.close()
        } catch (e: Exception) {
            Log.w(TAG, "recognizer close failed", e)
        }
        if (::webView.isInitialized) {
            webView.removeJavascriptInterface("AndroidOcr")
            webView.destroy()
        }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "MainActivity"
    }
}
