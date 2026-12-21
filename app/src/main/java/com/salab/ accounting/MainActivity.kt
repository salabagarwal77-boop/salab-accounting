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
import androidx.core.content.FileProvider
import java.io.File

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

        webView.addJavascriptInterface(NativeBridge(this, webView), "SalabNative")
        webView.loadUrl("file:///android_asset/www/index.html")

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val js = "(function(){var d=document.getElementById('drawer');if(d&&d.classList.contains('open')){if(typeof UI!=='undefined'&&UI.closeAll)UI.closeAll();else d.classList.remove('open');return 'CLOSED_DRAWER';}var m=Array.from(document.querySelectorAll('.modal.open'));if(m.length>0){m[m.length-1].classList.remove('open');if(document.querySelectorAll('.modal.open').length===0){var ov=document.getElementById('overlay');if(ov)ov.style.display='none';}return 'CLOSED_MODAL';}if(typeof UI!=='undefined'&&UI.curTab&&UI.curTab!=='parties'){UI.goTab('parties');return 'WENT_HOME';}return 'HOME';})();"
                webView.evaluateJavascript(js) { result ->
                    val res = result?.replace("\"", "") ?: "HOME"
                    if (res == "HOME") {
                        val now = System.currentTimeMillis()
                        if (now - lastBackPressTime < 2000) {
                            finish()
                        } else {
                            lastBackPressTime = now
                            Toast.makeText(
                                this@MainActivity,
                                "App band karne ke liye dobara Back dabayein",
                                Toast.LENGTH_SHORT
                            ).show()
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
        fun saveAndShareFile(filename: String, content: String, mimeType: String) {
            webView.post {
                try {
                    val safeName = filename.ifBlank { "salab_export.txt" }
                        .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                    val file = File(context.cacheDir, safeName)
                    file.writeText(content, Charsets.UTF_8)

                    val uri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        file
                    )
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = mimeType.ifBlank { "text/plain" }
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, safeName)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(intent, "Save / Share $safeName"))
                } catch (e: Exception) {
                    Toast.makeText(context, "Export error: ${e.message}", Toast.LENGTH_LONG).show()
                }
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
