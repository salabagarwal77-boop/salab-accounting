package com.salab.accounting

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var lastBackPressTime: Long = 0
    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = filePathCallback ?: return@registerForActivityResult
        filePathCallback = null
        if (result.resultCode == RESULT_OK && result.data != null) {
            val data = result.data!!
            val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, data)
            if (uris != null && uris.isNotEmpty()) {
                callback.onReceiveValue(uris)
            } else if (data.data != null) {
                callback.onReceiveValue(arrayOf(data.data!!))
            } else {
                callback.onReceiveValue(null)
            }
        } else {
            callback.onReceiveValue(null)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        webView = WebView(this)
        setContentView(webView)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = true
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = true
            builtInZoomControls = false
            displayZoomControls = false
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                this@MainActivity.filePathCallback?.onReceiveValue(null)
                this@MainActivity.filePathCallback = filePathCallback
                return try {
                    val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                        val mimeTypes = fileChooserParams?.acceptTypes
                            ?.filter { !it.isNullOrBlank() }
                            ?.toTypedArray()
                        if (mimeTypes != null && mimeTypes.isNotEmpty()) {
                            putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes)
                        }
                    }
                    fileChooserLauncher.launch(Intent.createChooser(intent, "Select File"))
                    true
                } catch (e: Exception) {
                    this@MainActivity.filePathCallback?.onReceiveValue(null)
                    this@MainActivity.filePathCallback = null
                    Toast.makeText(this@MainActivity, "File picker unavailable", Toast.LENGTH_SHORT).show()
                    false
                }
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean = false
        }

        // Native Kotlin bridge (ready for Print/PDF & future Billing)
        webView.addJavascriptInterface(NativeBridge(this, webView), "SalabNative")

        // Load offline app from assets/www/index.html
        webView.loadUrl("file:///android_asset/www/index.html")

        // Smart Hardware Back Button & Swipe-Back handling
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val js = "(function(){var m=Array.from(document.querySelectorAll('.modal.open'));if(m.length>0){m[m.length-1].classList.remove('open');return 'CLOSED_MODAL';}if(typeof handleAppBack==='function'){return handleAppBack()?'HANDLED':'HOME';}return 'HOME';})();"
                webView.evaluateJavascript(js) { result ->
                    val res = result?.replace("\"", "") ?: "HOME"
                    if (res == "HOME") {
                        if (webView.canGoBack()) {
                            webView.goBack()
                        } else {
                            val now = System.currentTimeMillis()
                            if (now - lastBackPressTime < 2000) {
                                finish()
                            } else {
                                lastBackPressTime = now
                                Toast.makeText(
                                    this@MainActivity,
                                    "Press back again to exit",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
                }
            }
        })
    }

    class NativeBridge(private val context: Context, private val webView: WebView) {
        @JavascriptInterface
        fun printPage(jobName: String) {
            webView.post {
                val printManager = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
                val printAdapter = webView.createPrintDocumentAdapter(jobName.ifBlank { "Salab_Invoice" })
                printManager.print(
                    jobName.ifBlank { "Salab_Invoice" },
                    printAdapter,
                    PrintAttributes.Builder().build()
                )
            }
        }

        @JavascriptInterface
        fun showToast(msg: String) {
            webView.post {
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
