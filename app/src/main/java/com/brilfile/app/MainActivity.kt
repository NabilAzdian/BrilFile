package com.brilfile.app

import android.app.AlertDialog
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.View
import android.webkit.WebView
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : AppCompatActivity() {

    private var currentLocalFile: File? = null
    private var currentFileName: String = ""
    private var extractedText: String = ""
    private var currentPage = 0
    private var totalPages = 0

    private var pendingAction = ""
    private var pendingMergeUris: List<Uri> = emptyList()
    private var loadingDialog: AlertDialog? = null

    private lateinit var tvFileName: TextView
    private lateinit var ivPdfPreview: ImageView
    private lateinit var webViewPreview: WebView
    private lateinit var layoutPdfNav: LinearLayout
    private lateinit var tvPageIndicator: TextView

    private val openDocLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { loadDocument(it) }
    }

    private val openMultiplePdfsLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.size < 2) {
            Toast.makeText(this, "Pilih minimal 2 file PDF untuk digabung", Toast.LENGTH_SHORT).show()
            return@registerForActivityResult
        }
        pendingMergeUris = uris
        pendingAction = "MERGE"
        saveDocLauncher.launch("BrilFile_Merged.pdf")
    }

    private val saveDocLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { targetUri: Uri? ->
        targetUri?.let { executeSaveAction(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        DocumentEngine.init(this)

        tvFileName = findViewById(R.id.tvFileName)
        ivPdfPreview = findViewById(R.id.ivPdfPreview)
        webViewPreview = findViewById(R.id.webViewPreview)
        layoutPdfNav = findViewById(R.id.layoutPdfNav)
        tvPageIndicator = findViewById(R.id.tvPageIndicator)

        webViewPreview.settings.apply {
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
        }
        webViewPreview.loadDataWithBaseURL(
            null,
            "<p style='font-family:sans-serif;color:#64748B;padding:16px;'>Pilih dokumen (PDF, DOCX, PPTX, XLSX, TXT) untuk membuka atau mengonversi...</p>",
            "text/html",
            "UTF-8",
            null
        )

        findViewById<Button>(R.id.btnPickFile).setOnClickListener {
            openDocLauncher.launch(
                arrayOf(
                    "application/pdf",
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    "text/plain"
                )
            )
        }

        findViewById<Button>(R.id.btnPrevPage).setOnClickListener {
            if (currentPage > 0) {
                currentPage--
                showPdfPage()
            }
        }

        findViewById<Button>(R.id.btnNextPage).setOnClickListener {
            if (currentPage < totalPages - 1) {
                currentPage++
                showPdfPage()
            }
        }

        findViewById<Button>(R.id.btnConvertToPdf).setOnClickListener {
            if (currentLocalFile == null) {
                Toast.makeText(this, "Pilih dokumen terlebih dahulu", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            pendingAction = "PDF"
            val baseName = currentFileName.substringBeforeLast('.')
            saveDocLauncher.launch("${baseName}_brilfile.pdf")
        }

        findViewById<Button>(R.id.btnConvertToDocx).setOnClickListener {
            if (currentLocalFile == null) {
                Toast.makeText(this, "Pilih dokumen terlebih dahulu", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            pendingAction = "DOCX"
            val baseName = currentFileName.substringBeforeLast('.')
            saveDocLauncher.launch("${baseName}_brilfile.docx")
        }

        findViewById<Button>(R.id.btnMergePdf).setOnClickListener {
            openMultiplePdfsLauncher.launch(arrayOf("application/pdf"))
        }

        findViewById<Button>(R.id.btnCompressPdf).setOnClickListener {
            val file = currentLocalFile
            if (file == null || !currentFileName.lowercase().endsWith(".pdf")) {
                Toast.makeText(this, "Buka file PDF terlebih dahulu untuk dikompres", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            pendingAction = "COMPRESS"
            val baseName = currentFileName.substringBeforeLast('.')
            saveDocLauncher.launch("${baseName}_compressed.pdf")
        }
    }

    private fun loadDocument(uri: Uri) {
        currentFileName = getFileName(uri)
        tvFileName.text = "File: $currentFileName"
        showLoading("Membuka dokumen...")

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                currentLocalFile?.delete()
                val localFile = DocumentEngine.copyUriToTempFile(this@MainActivity, uri, currentFileName)
                currentLocalFile = localFile

                val isPdf = currentFileName.lowercase().endsWith(".pdf")
                extractedText = DocumentEngine.extractTextFromFile(localFile)

                if (isPdf) {
                    totalPages = DocumentEngine.getPdfPageCount(localFile)
                    currentPage = 0
                    withContext(Dispatchers.Main) {
                        hideLoading()
                        webViewPreview.visibility = View.GONE
                        ivPdfPreview.visibility = View.VISIBLE
                        layoutPdfNav.visibility = View.VISIBLE
                        showPdfPage()
                    }
                } else {
                    val htmlContent = DocumentEngine.renderOfficeToHtml(localFile)
                    withContext(Dispatchers.Main) {
                        hideLoading()
                        ivPdfPreview.visibility = View.GONE
                        layoutPdfNav.visibility = View.GONE
                        webViewPreview.visibility = View.VISIBLE
                        webViewPreview.loadDataWithBaseURL(null, htmlContent, "text/html", "UTF-8", null)
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    hideLoading()
                    Toast.makeText(this@MainActivity, "Gagal membaca file: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun showPdfPage() {
        val file = currentLocalFile ?: return
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val bmp = DocumentEngine.renderPdfPage(file, currentPage)
                withContext(Dispatchers.Main) {
                    ivPdfPreview.setImageBitmap(bmp)
                    tvPageIndicator.text = "${currentPage + 1} / $totalPages"
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@MainActivity, "Gagal merender halaman: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun executeSaveAction(targetUri: Uri) {
        showLoading("Memproses dokumen...")
        lifecycleScope.launch(Dispatchers.IO) {
            val tempExt = if (pendingAction == "DOCX") "docx" else "pdf"
            val tempOutput = File(cacheDir, "export_result.$tempExt")
            try {
                when (pendingAction) {
                    "PDF" -> DocumentEngine.convertTextToPdf(extractedText, tempOutput)
                    "DOCX" -> DocumentEngine.convertTextToDocx(extractedText, tempOutput)
                    "MERGE" -> DocumentEngine.mergePdfs(this@MainActivity, pendingMergeUris, tempOutput)
                    "COMPRESS" -> currentLocalFile?.let { DocumentEngine.compressPdf(it, tempOutput, 55) }
                }

                contentResolver.openOutputStream(targetUri)?.use { out ->
                    tempOutput.inputStream().use { input -> input.copyTo(out) }
                }

                withContext(Dispatchers.Main) {
                    hideLoading()
                    Toast.makeText(this@MainActivity, "Berhasil disimpan!", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    hideLoading()
                    Toast.makeText(this@MainActivity, "Gagal memproses: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                }
            } finally {
                tempOutput.delete()
            }
        }
    }

    private fun showLoading(message: String) {
        if (loadingDialog?.isShowing == true) return
        val progressBar = ProgressBar(this).apply { setPadding(0, 24, 0, 24) }
        loadingDialog = AlertDialog.Builder(this)
            .setTitle(message)
            .setView(progressBar)
            .setCancelable(false)
            .create()
        loadingDialog?.show()
    }

    private fun hideLoading() {
        loadingDialog?.dismiss()
        loadingDialog = null
    }

    private fun getFileName(uri: Uri): String {
        var name = "document"
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (cursor.moveToFirst() && nameIndex >= 0) {
                name = cursor.getString(nameIndex)
            }
        }
        return name
    }
}
