package com.bankruptcy.helper.model

data class CreditorItem(
    val name: String,
    val debtAmount: Double,
    val sourceFile: String
)

data class DebtorSummary(
    val fullName: String = "",
    val inn: String = "",
    val totalDebt: Double = 0.0,
    val creditors: List<CreditorItem> = emptyList(),
    val processedFiles: List<String> = emptyList()
)

object BankruptcyTextParser {

    private val amountRegex = Regex("""(\d[\d\s]{1,18}(?:[.,]\d{1,2})?)\s*(?:руб\.?|₽|р\.)?""", RegexOption.IGNORE_CASE)
    private val innRegex = Regex("""\b\d{12}\b|\b\d{10}\b""")
    private val fioRegex = Regex("""([А-ЯЁ][а-яё]+\s+[А-ЯЁ][а-яё]+(?:\s+[А-ЯЁ][а-яё]+)?)""")

    private val knownCreditors = listOf(
        "Сбербанк", "Т-Банк", "Тинькофф", "Альфа-Банк", "ВТБ",
        "Газпромбанк", "Совкомбанк", "МТС Банк", "Озон Банк", "ФССП",
        "ФНС", "Микрозайм", "Займер", "Веббанкир", "Екапуста"
    )

    fun parseDocument(fileName: String, rawText: String): DebtorSummary {
        val cleaned = rawText.replace('\u00A0', ' ').trim()
        if (cleaned.isEmpty()) {
            return DebtorSummary(processedFiles = listOf(fileName))
        }

        val inn = innRegex.find(cleaned)?.value.orEmpty()
        val fio = fioRegex.findAll(cleaned)
            .map { it.value.trim() }
            .firstOrNull { candidate ->
                val parts = candidate.split(Regex("""\s+"""))
                parts.size in 2..3 && parts.none { word ->
                    word.equals("Арбитражный", true) ||
                        word.equals("Область", true) ||
                        word.equals("Республика", true) ||
                        word.equals("Российская", true) ||
                        word.equals("Федерация", true)
                }
            }.orEmpty()

        val foundCreditors = mutableListOf<CreditorItem>()
        val lines = cleaned.lines().map { it.trim() }.filter { it.isNotEmpty() }

        for (line in lines) {
            val matchedBank = knownCreditors.firstOrNull { bank ->
                line.contains(bank, ignoreCase = true)
            }
            if (matchedBank != null) {
                val sum = extractMaxAmount(line)
                foundCreditors.add(
                    CreditorItem(
                        name = matchedBank,
                        debtAmount = sum,
                        sourceFile = fileName
                    )
                )
            }
        }

        val totalFromLines = foundCreditors.sumOf { it.debtAmount }
        val totalDebt = if (totalFromLines > 0.0) {
            totalFromLines
        } else {
            extractMaxAmount(cleaned)
        }

        return DebtorSummary(
            fullName = fio,
            inn = inn,
            totalDebt = totalDebt,
            creditors = foundCreditors,
            processedFiles = listOf(fileName)
        )
    }

    private fun extractMaxAmount(text: String): Double {
        return amountRegex.findAll(text)
            .mapNotNull { match ->
                val rawNum = match.groupValues[1]
                    .replace(" ", "")
                    .replace(",", ".")
                rawNum.toDoubleOrNull()
            }
            .filter { it >= 100.0 && it < 10_000_000_000.0 }
            .maxOrNull() ?: 0.0
    }
}
