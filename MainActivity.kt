package com.bankruptcy.helper

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Button
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.bankruptcy.helper.data.CourtSearchRepository
import com.bankruptcy.helper.model.BankruptcyTextParser
import com.bankruptcy.helper.model.CreditorItem
import com.bankruptcy.helper.ocr.DocumentTextExtractor
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var courtRepository: CourtSearchRepository
    private lateinit var textExtractor: DocumentTextExtractor

    private lateinit var courtInput: EditText
    private lateinit var courtAddressInput: EditText
    private lateinit var statusText: TextView
    private lateinit var debtorFioInput: EditText
    private lateinit var debtorInnInput: EditText
    private lateinit var totalDebtText: TextView
    private lateinit var creditorsListText: TextView
    private lateinit var filesListText: TextView

    private val collectedCreditors = mutableListOf<CreditorItem>()
    private val collectedFiles = mutableListOf<String>()
    private var totalDebtSum = 0.0

    private val pickDocumentsLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNullOrEmpty()) return@registerForActivityResult
        processSelectedUris(uris)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        courtRepository = CourtSearchRepository(this)
        textExtractor = DocumentTextExtractor(this)

        val scrollView = ScrollView(this)
        val container = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(36, 48, 36, 64)
        }

        val titleView = TextView(this).apply {
            text = "Банкротство Помощник (v2.0)"
            textSize = 22f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }

        statusText = TextView(this).apply {
            text = "Готов к работе: введите суд или загрузите документы должника"
            setPadding(0, 16, 0, 24)
        }

        val courtLabel = TextView(this).apply {
            text = "Суд"
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }

        courtInput = EditText(this).apply {
            hint = "Например: Арбитражный суд Тверской области"
        }

        courtAddressInput = EditText(this).apply {
            hint = "Адрес суда (заполнится автоматически)"
        }

        val findCourtButton = Button(this).apply {
            text = "Найти адрес суда"
            setOnClickListener {
                val query = courtInput.text.toString()
                lifecycleScope.launch {
                    statusText.text = "Ищем адрес суда..."
                    val found = courtRepository.findCourtAddress(query)
                    if (!found.isNullOrBlank()) {
                        courtAddressInput.setText(found)
                        statusText.text = "Адрес суда найден"
                    } else {
                        statusText.text = "Адрес не найден — можно ввести вручную"
                    }
                }
            }
        }

        val docsLabel = TextView(this).apply {
            text = "Документы должника (OCR)"
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, 28, 0, 8)
        }

        val pickDocsButton = Button(this).apply {
            text = "Загрузить документы (PDF / фото)"
            setOnClickListener {
                pickDocumentsLauncher.launch(arrayOf("application/pdf", "image/*", "text/*"))
            }
        }

        val debtorLabel = TextView(this).apply {
            text = "Данные должника"
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, 28, 0, 8)
        }

        debtorFioInput = EditText(this).apply {
            hint = "ФИО должника"
        }

        debtorInnInput = EditText(this).apply {
            hint = "ИНН должника"
        }

        totalDebtText = TextView(this).apply {
            text = "Итого долг: 0 ₽"
            textSize = 18f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, 24, 0, 12)
        }

        val creditorsTitle = TextView(this).apply {
            text = "Кредиторы:"
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, 12, 0, 4)
        }

        creditorsListText = TextView(this).apply {
            text = "Пока не определены"
        }

        val filesTitle = TextView(this).apply {
            text = "Обработанные файлы:"
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, 16, 0, 4)
        }

        filesListText = TextView(this).apply {
            text = "Файлы ещё не загружены"
        }

        val clearButton = Button(this).apply {
            text = "Очистить результаты"
            setOnClickListener {
                collectedCreditors.clear()
                collectedFiles.clear()
                totalDebtSum = 0.0
                debtorFioInput.setText("")
                debtorInnInput.setText("")
                courtAddressInput.setText("")
                renderSummary()
                statusText.text = "Данные очищены"
            }
        }

        container.addView(titleView)
        container.addView(statusText)
        container.addView(courtLabel)
        container.addView(courtInput)
        container.addView(courtAddressInput)
        container.addView(findCourtButton)
        container.addView(docsLabel)
        container.addView(pickDocsButton)
        container.addView(debtorLabel)
        container.addView(debtorFioInput)
        container.addView(debtorInnInput)
        container.addView(totalDebtText)
        container.addView(creditorsTitle)
        container.addView(creditorsListText)
        container.addView(filesTitle)
        container.addView(filesListText)
        container.addView(clearButton)

        scrollView.addView(container)
        setContentView(scrollView)
    }

    private fun processSelectedUris(uris: List<Uri>) {
        lifecycleScope.launch {
            statusText.text = "Распознаём документы (${uris.size})..."
            for (uri in uris) {
                val fileName = resolveDisplayName(uri)
                val mimeType = contentResolver.getType(uri)
                val extracted = textExtractor.extractFromUri(uri, mimeType)
                val parsed = BankruptcyTextParser.parseDocument(fileName, extracted.text)

                if (parsed.fullName.isNotBlank() && debtorFioInput.text.isNullOrBlank()) {
                    debtorFioInput.setText(parsed.fullName)
                }
                if (parsed.inn.isNotBlank() && debtorInnInput.text.isNullOrBlank()) {
                    debtorInnInput.setText(parsed.inn)
                }

                collectedFiles.add("$fileName (стр.: ${extracted.pageCount})")
                collectedCreditors.addAll(parsed.creditors)
                if (parsed.totalDebt > 0.0) {
                    totalDebtSum += parsed.totalDebt
                }
            }
            renderSummary()
            statusText.text = "Обработка завершена"
        }
    }

    private fun renderSummary() {
        val formatter = NumberFormat.getCurrencyInstance(Locale("ru", "RU")).apply {
            maximumFractionDigits = 2
        }
        totalDebtText.text = "Итого долг: ${formatter.format(totalDebtSum)}"

        creditorsListText.text = if (collectedCreditors.isEmpty()) {
            "Кредиторы по тексту пока не выделены"
        } else {
            collectedCreditors.joinToString("\n") { item ->
                val sumLabel = if (item.debtAmount > 0.0) formatter.format(item.debtAmount) else "сумма не указана"
                "• ${item.name} — $sumLabel (${item.sourceFile})"
            }
        }

        filesListText.text = if (collectedFiles.isEmpty()) {
            "Файлы ещё не загружены"
        } else {
            collectedFiles.joinToString("\n") { "• $it" }
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (nameIndex >= 0 && cursor.moveToFirst()) {
                return cursor.getString(nameIndex)
            }
        }
        return uri.lastPathSegment ?: "document"
    }
}
