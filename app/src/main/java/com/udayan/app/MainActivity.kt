package com.udayan.app

import android.os.Bundle
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import java.io.IOException
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import android.util.Base64
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.firestore.FirebaseFirestore
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.security.MessageDigest
import java.security.SecureRandom

data class Deposit(val member: String, val date: String, val amount: Double, val period: String = date.take(7), val fine: Double = 0.0)
data class Expense(val title: String, val date: String, val amount: Double)
data class Investment(val title: String, val date: String, val amount: Double, val returned: Double, val documentUrl: String = "")
data class FineCharge(val member: String, val date: String, val reason: String, val amount: Double)
data class FinePayment(val member: String, val date: String, val amount: Double)
data class TradeRecord(val type: String, val item: String, val party: String, val date: String, val quantity: Double, val unitPrice: Double, val total: Double, val receiptNo: String)
data class MemberProfile(val member: String, val fullName: String, val phone: String, val address: String, val memberNo: String, val joinDate: String, val bio: String)

private fun sha256Hex(value: String): String {
    val bytes = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
    return bytes.joinToString("") { "%02x".format(it) }
}


private fun exportAnnualPdf(context: Context, year: String, members: List<String>, deposits: List<Deposit>, expenses: List<Expense>, investments: List<Investment>): String? {
    val pdf = PdfDocument()
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12f; typeface = Typeface.create("sans-serif", Typeface.NORMAL) }
    val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 20f; typeface = Typeface.create("sans-serif", Typeface.BOLD) }
    var pageNo = 1
    var y = 48f
    var page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNo).create())
    var canvas = page.canvas
    fun line(text: String, bold: Boolean = false) {
        if (y > 790f) { pdf.finishPage(page); pageNo++; page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNo).create()); canvas = page.canvas; y = 48f }
        canvas.drawText(text, 36f, y, if (bold) titlePaint else paint)
        y += if (bold) 32f else 22f
    }
    fun money(v: Double) = "BDT " + String.format(Locale.US, "%.2f", v)
    val ds = deposits.filter { it.period.startsWith(year) }
    val es = expenses.filter { it.date.startsWith(year) }
    val ins = investments.filter { it.date.startsWith(year) }
    val td = ds.sumOf { it.amount + it.fine }; val te = es.sumOf { it.amount }
    val ti = ins.sumOf { it.amount }; val tr = ins.sumOf { it.returned }
    line("UDAYAN ORGANIZATION", true); line("Annual Financial Summary - $year", true)
    line("Total contribution: " + money(td)); line("Total expenses: " + money(te))
    line("Total investment: " + money(ti)); line("Investment returned: " + money(tr))
    line("Cash surplus: " + money(td - te - ti + tr)); y += 12f
    line("MONTHLY CONTRIBUTIONS", true)
    for (month in 1..12) { val m = "%02d".format(month); line("$year-$m : " + money(ds.filter { it.period == "$year-$m" }.sumOf { it.amount + it.fine })) }
    y += 12f; line("MEMBER-WISE ANNUAL CONTRIBUTIONS", true)
    members.forEach { member -> line("$member : " + money(ds.filter { it.member == member }.sumOf { it.amount + it.fine })) }
    y += 12f; line("EXPENSE DETAILS", true)
    es.forEach { line("${it.date}  ${it.title}  " + money(it.amount)) }
    y += 12f; line("INVESTMENT DETAILS", true)
    ins.forEach { line("${it.date}  ${it.title}  Invested " + money(it.amount) + " / Returned " + money(it.returned)) }
    pdf.finishPage(page)
    return try {
        val name = "Udayan_Annual_Report_$year.pdf"
        val output = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME, name); put(MediaStore.Downloads.MIME_TYPE, "application/pdf"); put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS) }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("PDF create failed")
            context.contentResolver.openOutputStream(uri) ?: throw IOException("PDF open failed")
        } else {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: throw IOException("Storage unavailable")
            java.io.File(dir, name).outputStream()
        }
        output.use { pdf.writeTo(it) }; name
    } finally { pdf.close() }
}

private fun exportTradeReceipt(context: Context, record: TradeRecord): String {
    val pdf = PdfDocument()
    try {
        val page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
        val canvas = page.canvas
        val title = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 22f; typeface = Typeface.create("sans-serif", Typeface.BOLD) }
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 15f }
        fun line(value: String, y: Float, p: Paint = body) { canvas.drawText(value, 42f, y, p) }
        line("UDAYAN ORGANIZATION", 70f, title)
        line(if (record.type == "ক্রয়") "PURCHASE RECEIPT" else "SALES RECEIPT", 112f, title)
        line("Receipt No: ${record.receiptNo}", 160f); line("Date: ${record.date}", 190f)
        line("Party: ${record.party}", 220f); line("Item: ${record.item}", 270f)
        line("Quantity: ${record.quantity}", 310f)
        line("Unit price: BDT ${String.format(Locale.US, "%.2f", record.unitPrice)}", 350f)
        line("Total: BDT ${String.format(Locale.US, "%.2f", record.total)}", 400f, title)
        line("UDAYAN ORGANIZATION", 500f)
        pdf.finishPage(page)
        val name = "Udayan_${record.receiptNo}.pdf"
        val output = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("PDF create failed")
            context.contentResolver.openOutputStream(uri) ?: throw IOException("PDF open failed")
        } else {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: throw IOException("Storage unavailable")
            java.io.File(dir, name).outputStream()
        }
        output.use { pdf.writeTo(it) }
        return name
    } finally { pdf.close() }
}


private fun downloadMemberDocument(context: Context, encoded: String, fileName: String, mimeType: String): String {
    val bytes = Base64.decode(encoded, Base64.DEFAULT)
    val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(90).ifBlank { "udayan_document" }
    val values = ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, safeName)
        put(MediaStore.Downloads.MIME_TYPE, mimeType)
        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
    }
    val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        ?: throw IOException("ডাউনলোড তৈরি হয়নি")
    context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
        ?: throw IOException("ফাইল লেখা যায়নি")
    return safeName
}

class MainActivity : ComponentActivity() {

    private val defaultMembers = listOf(
        "Ashraful Islam",
        "Imran Mahmud",
        "Khairul Bashar",
        "Rashed Shekh",
        "Shariful Islam-1 Brimagura",
        "Shariful Mridha-2 Jamalpur",
        "A. Rahman",
        "Toriqul Islam",
        "Mubin Molla",
        "Babu Kazi"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("udayan_data", MODE_PRIVATE)

        fun loadMembers(): MutableList<String> {
            val saved = prefs.getString("members", null) ?: return defaultMembers.toMutableList()
            return try {
                val a = JSONArray(saved)
                MutableList(a.length()) { a.getString(it) }
            } catch (_: Exception) {
                defaultMembers.toMutableList()
            }
        }

        fun loadRecords(key: String): JSONArray {
            return try {
                JSONArray(prefs.getString(key, "[]"))
            } catch (_: Exception) {
                JSONArray()
            }
        }

        val memberData = loadMembers()
        val depositData = loadRecords("deposits")
        val expenseData = loadRecords("expenses")
        val investmentData = loadRecords("investments")
        val fineChargeData = loadRecords("fineCharges")
        val finePaymentData = loadRecords("finePayments")
        val tradeData = loadRecords("tradeRecords")
        val profileData = loadRecords("memberProfiles")

        fun saveMembers() {
            val a = JSONArray()
            memberData.forEach { a.put(it) }
            prefs.edit().putString("members", a.toString()).apply()
        }

        fun saveRecords(key: String, a: JSONArray) {
            prefs.edit().putString(key, a.toString()).apply()
        }

        if (expenseData.length() == 0) {
            expenseData.put(JSONObject()
                .put("title", "গরুর চিকিৎসা")
                .put("date", "2026-10-12")
                .put("amount", 720.0))
            saveRecords("expenses", expenseData)
        }

        if (depositData.length() == 0) {
            val historicalDeposits = listOf(
                Deposit("Ashraful Islam", "2026-04-24", 1000.0, "2026-04", 0.0),
                Deposit("Ashraful Islam", "2026-05-13", 5000.0, "2026-05", 0.0),
                Deposit("Ashraful Islam", "2026-06-03", 5000.0, "2026-06", 0.0),
                Deposit("Ashraful Islam", "2026-07-05", 5000.0, "2026-07", 0.0),
                Deposit("Ashraful Islam", "2026-08-08", 5000.0, "2026-08", 0.0),
                Deposit("Ashraful Islam", "2026-09-04", 5000.0, "2026-09", 0.0),
                Deposit("Ashraful Islam", "2026-10-07", 5000.0, "2026-10", 0.0),
                Deposit("Ashraful Islam", "2026-11-03", 5000.0, "2026-11", 0.0),
                Deposit("Ashraful Islam", "2026-12-06", 5000.0, "2026-12", 0.0),
                Deposit("Imran Mahmud", "2026-04-24", 1000.0, "2026-04", 0.0),
                Deposit("Imran Mahmud", "2026-05-01", 5000.0, "2026-05", 0.0),
                Deposit("Imran Mahmud", "2026-06-14", 5000.0, "2026-06", 0.0),
                Deposit("Imran Mahmud", "2026-07-02", 5000.0, "2026-07", 0.0),
                Deposit("Imran Mahmud", "2026-08-20", 5000.0, "2026-08", 0.0),
                Deposit("Imran Mahmud", "2026-09-04", 5000.0, "2026-09", 0.0),
                Deposit("Imran Mahmud", "2026-10-06", 5000.0, "2026-10", 0.0),
                Deposit("Imran Mahmud", "2026-11-03", 5000.0, "2026-11", 0.0),
                Deposit("Imran Mahmud", "2026-12-01", 5000.0, "2026-12", 0.0),
                Deposit("Khairul Bashar", "2026-04-24", 1000.0, "2026-04", 0.0),
                Deposit("Khairul Bashar", "2026-05-07", 5000.0, "2026-05", 0.0),
                Deposit("Khairul Bashar", "2026-06-13", 5000.0, "2026-06", 0.0),
                Deposit("Khairul Bashar", "2026-07-05", 5000.0, "2026-07", 0.0),
                Deposit("Khairul Bashar", "2026-08-09", 5000.0, "2026-08", 0.0),
                Deposit("Khairul Bashar", "2026-09-04", 5000.0, "2026-09", 0.0),
                Deposit("Khairul Bashar", "2026-10-04", 5000.0, "2026-10", 0.0),
                Deposit("Khairul Bashar", "2026-11-03", 5000.0, "2026-11", 0.0),
                Deposit("Khairul Bashar", "2026-12-02", 5000.0, "2026-12", 0.0),
                Deposit("Rashed Shekh", "2026-04-22", 1000.0, "2026-04", 0.0),
                Deposit("Rashed Shekh", "2026-05-07", 5000.0, "2026-05", 0.0),
                Deposit("Rashed Shekh", "2026-06-15", 3000.0, "2026-06", 0.0),
                Deposit("Rashed Shekh", "2026-07-08", 7000.0, "2026-07", 0.0),
                Deposit("Rashed Shekh", "2026-09-11", 4000.0, "2026-09", 0.0),
                Deposit("Rashed Shekh", "2026-10-15", 1000.0, "2026-10", 0.0),
                Deposit("Rashed Shekh", "2026-11-04", 5000.0, "2026-11", 0.0),
                Deposit("Rashed Shekh", "2026-12-06", 5000.0, "2026-12", 0.0),
                Deposit("Shariful Islam-1 Brimagura", "2026-04-24", 1000.0, "2026-04", 0.0),
                Deposit("Shariful Islam-1 Brimagura", "2026-05-12", 5000.0, "2026-05", 0.0),
                Deposit("Shariful Islam-1 Brimagura", "2026-06-04", 5000.0, "2026-06", 0.0),
                Deposit("Shariful Islam-1 Brimagura", "2026-07-09", 5000.0, "2026-07", 0.0),
                Deposit("Shariful Islam-1 Brimagura", "2026-08-09", 5000.0, "2026-08", 0.0),
                Deposit("Shariful Islam-1 Brimagura", "2026-09-11", 5000.0, "2026-09", 0.0),
                Deposit("Shariful Islam-1 Brimagura", "2026-10-04", 5000.0, "2026-10", 0.0),
                Deposit("Shariful Islam-1 Brimagura", "2026-11-09", 5000.0, "2026-11", 0.0),
                Deposit("Shariful Islam-1 Brimagura", "2026-12-12", 5000.0, "2026-12", 0.0),
                Deposit("Shariful Mridha-2 Jamalpur", "2026-04-28", 1000.0, "2026-04", 0.0),
                Deposit("Shariful Mridha-2 Jamalpur", "2026-05-14", 5000.0, "2026-05", 0.0),
                Deposit("Shariful Mridha-2 Jamalpur", "2026-06-23", 5000.0, "2026-06", 0.0),
                Deposit("Shariful Mridha-2 Jamalpur", "2026-07-02", 5000.0, "2026-07", 0.0),
                Deposit("Shariful Mridha-2 Jamalpur", "2026-08-20", 5000.0, "2026-08", 0.0),
                Deposit("Shariful Mridha-2 Jamalpur", "2026-09-13", 5000.0, "2026-09", 0.0),
                Deposit("A. Rahman", "2026-04-24", 1000.0, "2026-04", 0.0),
                Deposit("A. Rahman", "2026-05-07", 5000.0, "2026-05", 0.0),
                Deposit("A. Rahman", "2026-06-14", 5000.0, "2026-06", 0.0),
                Deposit("A. Rahman", "2026-07-06", 5000.0, "2026-07", 0.0),
                Deposit("A. Rahman", "2026-08-08", 5000.0, "2026-08", 0.0),
                Deposit("A. Rahman", "2026-10-10", 10000.0, "2026-10", 100.0),
                Deposit("A. Rahman", "2026-11-03", 5000.0, "2026-11", 0.0),
                Deposit("A. Rahman", "2026-12-10", 5000.0, "2026-12", 0.0),
                Deposit("Toriqul Islam", "2026-04-26", 1000.0, "2026-04", 0.0),
                Deposit("Toriqul Islam", "2026-05-12", 5000.0, "2026-05", 0.0),
                Deposit("Toriqul Islam", "2026-06-04", 5000.0, "2026-06", 0.0),
                Deposit("Toriqul Islam", "2026-07-16", 5000.0, "2026-07", 0.0),
                Deposit("Toriqul Islam", "2026-08-12", 5000.0, "2026-08", 0.0),
                Deposit("Toriqul Islam", "2026-09-20", 5000.0, "2026-09", 0.0),
                Deposit("Toriqul Islam", "2026-10-26", 5000.0, "2026-10", 0.0),
                Deposit("Toriqul Islam", "2026-11-06", 5000.0, "2026-11", 0.0),
                Deposit("Toriqul Islam", "2026-12-09", 5000.0, "2026-12", 0.0),
                Deposit("Mubin Molla", "2026-04-27", 1000.0, "2026-04", 0.0),
                Deposit("Mubin Molla", "2026-05-12", 5000.0, "2026-05", 0.0),
                Deposit("Mubin Molla", "2026-06-05", 5000.0, "2026-06", 0.0),
                Deposit("Mubin Molla", "2026-07-08", 5000.0, "2026-07", 0.0),
                Deposit("Mubin Molla", "2026-08-08", 5000.0, "2026-08", 0.0),
                Deposit("Mubin Molla", "2026-09-07", 5000.0, "2026-09", 0.0),
                Deposit("Mubin Molla", "2026-10-08", 5000.0, "2026-10", 0.0),
                Deposit("Mubin Molla", "2026-11-07", 5000.0, "2026-11", 0.0),
                Deposit("Mubin Molla", "2026-12-09", 5000.0, "2026-12", 0.0),
                Deposit("Babu Kazi", "2026-10-08", 20000.0, "2026-10", 0.0),
                Deposit("Babu Kazi", "2026-10-27", 16000.0, "2026-11", 0.0),
                Deposit("Babu Kazi", "2026-12-03", 5000.0, "2026-12", 0.0)
            )
            historicalDeposits.forEach { d ->
                depositData.put(JSONObject().put("member", d.member).put("date", d.date)
                    .put("amount", d.amount).put("period", d.period).put("fine", d.fine))
            }
            saveRecords("deposits", depositData)
        }

        fun money(value: Double) = "৳" + String.format(Locale.US, "%.2f", value)

        fun dateNow() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        fun yearNow() = dateNow().take(4)

        setContent {
            val context = LocalContext.current
            MaterialTheme {
                val auth = remember { FirebaseAuth.getInstance() }
                val db = remember { FirebaseFirestore.getInstance() }
                val adminUid = "d8zGZHDZj4ed8k9AkYVxHskrDPz2"
                var currentUser by remember { mutableStateOf(auth.currentUser) }
                var guestMode by remember { mutableStateOf(false) }
                var guestAccessGranted by remember { mutableStateOf(false) }
                var memberPasswordInput by remember { mutableStateOf("") }
                var memberPasswordHash by remember { mutableStateOf("") }
                var memberPasswordSalt by remember { mutableStateOf("") }
                var passwordLoading by remember { mutableStateOf(false) }
                var passwordMessage by remember { mutableStateOf("") }
                var newMemberPassword by remember { mutableStateOf("") }
                var confirmMemberPassword by remember { mutableStateOf("") }
                var currentAdminPassword by remember { mutableStateOf("") }
                var newAdminPassword by remember { mutableStateOf("") }
                var confirmAdminPassword by remember { mutableStateOf("") }
                var adminPasswordMessage by remember { mutableStateOf("") }
                var adminPasswordLoading by remember { mutableStateOf(false) }
                var commentName by remember { mutableStateOf("") }
                var commentText by remember { mutableStateOf("") }
                var comments by remember { mutableStateOf(listOf<Pair<String, String>>()) }
                var isAdmin by remember { mutableStateOf(auth.currentUser?.uid == adminUid) }
                var authLoading by remember { mutableStateOf(false) }
                var loginEmail by remember { mutableStateOf("") }
                var loginPassword by remember { mutableStateOf("") }
                var authMessage by remember { mutableStateOf("") }
                var showRegister by remember { mutableStateOf(false) }
                var registerMember by remember { mutableStateOf("") }
                var registerMemberMenu by remember { mutableStateOf(false) }
                var registerEmail by remember { mutableStateOf("") }
                var registerPassword by remember { mutableStateOf("") }
                var registerConfirmPassword by remember { mutableStateOf("") }
                var currentMemberName by remember { mutableStateOf("") }
                var pendingAccountRequests by remember { mutableStateOf(listOf<Pair<String, Map<String, Any>>>()) }
                var pendingDepositRequests by remember { mutableStateOf(listOf<Pair<String, Map<String, Any>>>()) }
                var pendingProfileRequests by remember { mutableStateOf(listOf<Pair<String, Map<String, Any>>>()) }
                var profilePending by remember { mutableStateOf(false) }
                var memberDepositDate by remember { mutableStateOf(dateNow()) }
                var memberDepositAmount by remember { mutableStateOf("") }
                var memberDepositNote by remember { mutableStateOf("") }
                var memberDepositMessage by remember { mutableStateOf("") }
                var page by remember { mutableStateOf("home") }
                var selectedMember by remember { mutableStateOf(memberData.firstOrNull() ?: "") }
                var depositDate by remember { mutableStateOf(dateNow()) }
                var depositAmount by remember { mutableStateOf("") }
                var editingDepositIndex by remember { mutableStateOf(-1) }
                var expenseTitle by remember { mutableStateOf("") }
                var expenseDate by remember { mutableStateOf(dateNow()) }
                var expenseAmount by remember { mutableStateOf("") }
                var editingExpenseIndex by remember { mutableStateOf(-1) }
                var investTitle by remember { mutableStateOf("") }
                var investDate by remember { mutableStateOf(dateNow()) }
                var investAmount by remember { mutableStateOf("") }
                var returnedAmount by remember { mutableStateOf("") }
                var investDocumentUrl by remember { mutableStateOf("") }
                var editingInvestmentIndex by remember { mutableStateOf(-1) }
                var fineDate by remember { mutableStateOf(dateNow()) }
                var fineReason by remember { mutableStateOf("") }
                var fineAmount by remember { mutableStateOf("") }
                var editingFineIndex by remember { mutableStateOf(-1) }
                var finePaymentAmount by remember { mutableStateOf("") }
                var tradeType by remember { mutableStateOf("ক্রয়") }
                var tradeItem by remember { mutableStateOf("") }
                var tradeParty by remember { mutableStateOf("") }
                var tradeDate by remember { mutableStateOf(dateNow()) }
                var tradeQuantity by remember { mutableStateOf("1") }
                var tradeUnitPrice by remember { mutableStateOf("") }
                var profileFullName by remember { mutableStateOf("") }
                var profilePhone by remember { mutableStateOf("") }
                var profileAddress by remember { mutableStateOf("") }
                var profileMemberNo by remember { mutableStateOf("") }
                var profileJoinDate by remember { mutableStateOf("") }
                var profileBio by remember { mutableStateOf("") }
                var reportYear by remember { mutableStateOf(yearNow()) }
                var message by remember { mutableStateOf("") }
                var memberMenu by remember { mutableStateOf(false) }
                var documentTarget by remember { mutableStateOf(memberData.firstOrNull() ?: "") }
                var documentUploader by remember { mutableStateOf("") }
                var selectedDocumentBytes by remember { mutableStateOf<ByteArray?>(null) }
                var selectedDocumentName by remember { mutableStateOf("") }
                var selectedDocumentMime by remember { mutableStateOf("application/octet-stream") }
                var documentMessage by remember { mutableStateOf("") }
                var documentBusy by remember { mutableStateOf(false) }
                var driveDocumentName by remember { mutableStateOf("") }
                var driveDocumentUrl by remember { mutableStateOf("") }
                var targetMenu by remember { mutableStateOf(false) }
                var pendingDocuments by remember { mutableStateOf(listOf<Map<String, Any>>()) }
                var approvedDocuments by remember { mutableStateOf(listOf<Map<String, Any>>()) }
                val documentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    if (uri != null) {
                        try {
                            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            if (bytes == null) documentMessage = "ফাইল পড়া যায়নি"
                            else if (bytes.size > 450 * 1024) {
                                selectedDocumentBytes = null
                                documentMessage = "ফাইল ৪৫০ KB-এর বেশি। ছোট PDF বা ছবি নির্বাচন করুন।"
                            } else {
                                selectedDocumentBytes = bytes
                                selectedDocumentName = uri.lastPathSegment?.substringAfterLast('/')?.take(100) ?: "document"
                                selectedDocumentMime = context.contentResolver.getType(uri) ?: "application/octet-stream"
                                documentMessage = "ফাইল নির্বাচন হয়েছে: $selectedDocumentName"
                            }
                        } catch (e: Exception) { documentMessage = "ফাইল পড়তে সমস্যা: ${e.localizedMessage}" }
                    }
                }

                val deposits = remember { mutableStateListOf<Deposit>().apply {
                    for (i in 0 until depositData.length()) {
                        val o = depositData.getJSONObject(i)
                        add(Deposit(o.getString("member"), o.getString("date"), o.getDouble("amount"), o.optString("period", o.getString("date").take(7)), o.optDouble("fine", 0.0)))
                    }
                } }
                val expenses = remember { mutableStateListOf<Expense>().apply {
                    for (i in 0 until expenseData.length()) {
                        val o = expenseData.getJSONObject(i)
                        add(Expense(o.getString("title"), o.getString("date"), o.getDouble("amount")))
                    }
                } }
                val investments = remember { mutableStateListOf<Investment>().apply {
                    for (i in 0 until investmentData.length()) {
                        val o = investmentData.getJSONObject(i)
                        add(Investment(o.getString("title"), o.getString("date"), o.getDouble("amount"), o.getDouble("returned"), o.optString("documentUrl", "")))
                    }
                } }
                val fineCharges = remember { mutableStateListOf<FineCharge>().apply {
                    for (i in 0 until fineChargeData.length()) {
                        val o = fineChargeData.getJSONObject(i)
                        add(FineCharge(o.getString("member"), o.getString("date"), o.optString("reason", ""), o.getDouble("amount")))
                    }
                } }
                val finePayments = remember { mutableStateListOf<FinePayment>().apply {
                    for (i in 0 until finePaymentData.length()) {
                        val o = finePaymentData.getJSONObject(i)
                        add(FinePayment(o.getString("member"), o.getString("date"), o.getDouble("amount")))
                    }
                } }
                val tradeRecords = remember { mutableStateListOf<TradeRecord>().apply {
                    for (i in 0 until tradeData.length()) {
                        val o = tradeData.getJSONObject(i)
                        add(TradeRecord(o.optString("type"), o.optString("item"), o.optString("party"), o.optString("date"), o.optDouble("quantity", 1.0), o.optDouble("unitPrice"), o.optDouble("total"), o.optString("receiptNo")))
                    }
                } }
                val memberProfiles = remember { mutableStateListOf<MemberProfile>().apply {
                    for (i in 0 until profileData.length()) {
                        val o = profileData.getJSONObject(i)
                        add(MemberProfile(o.optString("member"), o.optString("fullName"), o.optString("phone"), o.optString("address"), o.optString("memberNo"), o.optString("joinDate"), o.optString("bio")))
                    }
                } }

                fun syncToCloud() {
                    if (!isAdmin || currentUser == null) return
                    val cloudData = hashMapOf<String, Any>(
                        "members" to memberData.toList(),
                        "deposits" to deposits.map {
                            mapOf("member" to it.member, "date" to it.date, "amount" to it.amount,
                                "period" to it.period, "fine" to it.fine)
                        },
                        "expenses" to expenses.map {
                            mapOf("title" to it.title, "date" to it.date, "amount" to it.amount)
                        },
                        "investments" to investments.map {
                            mapOf("title" to it.title, "date" to it.date, "amount" to it.amount,
                                "returned" to it.returned, "documentUrl" to it.documentUrl)
                        },
                        "fineCharges" to fineCharges.map {
                            mapOf("member" to it.member, "date" to it.date, "reason" to it.reason, "amount" to it.amount)
                        },
                        "finePayments" to finePayments.map {
                            mapOf("member" to it.member, "date" to it.date, "amount" to it.amount)
                        },
                        "memberPasswordSalt" to memberPasswordSalt,
                        "memberPasswordHash" to memberPasswordHash,
                        "tradeRecords" to tradeRecords.map { mapOf("type" to it.type, "item" to it.item, "party" to it.party, "date" to it.date, "quantity" to it.quantity, "unitPrice" to it.unitPrice, "total" to it.total, "receiptNo" to it.receiptNo) },
                    )
                    db.collection("appData").document("ledger").set(cloudData)
                        .addOnFailureListener { message = "অনলাইনে সংরক্ষণ ব্যর্থ: ${it.localizedMessage}" }
                }

                fun saveDeposits() {
                    val a = JSONArray()
                    deposits.forEach {
                        a.put(JSONObject().put("member", it.member).put("date", it.date).put("amount", it.amount).put("period", it.period).put("fine", it.fine))
                    }
                    saveRecords("deposits", a)
                    syncToCloud()
                }

                fun saveExpenses() {
                    val a = JSONArray()
                    expenses.forEach {
                        a.put(JSONObject().put("title", it.title).put("date", it.date).put("amount", it.amount))
                    }
                    saveRecords("expenses", a)
                    syncToCloud()
                }

                fun saveInvestments() {
                    val a = JSONArray()
                    investments.forEach {
                        a.put(JSONObject().put("title", it.title).put("date", it.date)
                            .put("amount", it.amount).put("returned", it.returned).put("documentUrl", it.documentUrl))
                    }
                    saveRecords("investments", a)
                    syncToCloud()
                }

                fun saveMemberProfiles() {
                    val a = JSONArray()
                    memberProfiles.forEach { p -> a.put(JSONObject().put("member", p.member).put("fullName", p.fullName).put("phone", p.phone).put("address", p.address).put("memberNo", p.memberNo).put("joinDate", p.joinDate).put("bio", p.bio)) }
                    saveRecords("memberProfiles", a)
                    if (isAdmin && currentUser != null) {
                        db.collection("adminData").document("memberProfiles")
                            .set(mapOf("profiles" to memberProfiles.map { p -> mapOf("member" to p.member, "fullName" to p.fullName, "phone" to p.phone, "address" to p.address, "memberNo" to p.memberNo, "joinDate" to p.joinDate, "bio" to p.bio) }))
                            .addOnFailureListener { message = "প্রোফাইল অনলাইনে সংরক্ষণ হয়নি: ${it.localizedMessage}" }
                    }
                }

                fun saveTradeRecords() {
                    val a = JSONArray()
                    tradeRecords.forEach { t -> a.put(JSONObject().put("type", t.type).put("item", t.item).put("party", t.party).put("date", t.date).put("quantity", t.quantity).put("unitPrice", t.unitPrice).put("total", t.total).put("receiptNo", t.receiptNo)) }
                    saveRecords("tradeRecords", a)
                    syncToCloud()
                }

                fun saveFines() {
                    val charges = JSONArray()
                    fineCharges.forEach { charges.put(JSONObject().put("member", it.member).put("date", it.date).put("reason", it.reason).put("amount", it.amount)) }
                    saveRecords("fineCharges", charges)
                    val payments = JSONArray()
                    finePayments.forEach { payments.put(JSONObject().put("member", it.member).put("date", it.date).put("amount", it.amount)) }
                    saveRecords("finePayments", payments)
                    syncToCloud()
                }

                DisposableEffect(currentUser?.uid, isAdmin, guestMode, guestAccessGranted) {
                    if (currentUser == null && (!guestMode || !guestAccessGranted)) {
                        onDispose { }
                    } else {
                        val registration = db.collection("appData").document("ledger")
                            .addSnapshotListener { snapshot, error ->
                                if (error != null) {
                                    message = "অনলাইন তথ্য পড়া যায়নি: ${error.localizedMessage}"
                                } else if (snapshot != null && snapshot.exists()) {
                                    memberPasswordSalt = snapshot.getString("memberPasswordSalt") ?: memberPasswordSalt
                                    memberPasswordHash = snapshot.getString("memberPasswordHash") ?: memberPasswordHash
                                    val cloudMembers = snapshot.get("members") as? List<*>
                                    if (cloudMembers != null) {
                                        memberData.clear()
                                        memberData.addAll(cloudMembers.filterIsInstance<String>())
                                        saveMembers()
                                    }

                                    deposits.clear()
                                    (snapshot.get("deposits") as? List<*>)?.forEach { item ->
                                        val data = item as? Map<*, *> ?: return@forEach
                                        val member = data["member"] as? String ?: return@forEach
                                        val date = data["date"] as? String ?: return@forEach
                                        val amount = (data["amount"] as? Number)?.toDouble() ?: return@forEach
                                        deposits.add(Deposit(member, date, amount,
                                            data["period"] as? String ?: date.take(7),
                                            (data["fine"] as? Number)?.toDouble() ?: 0.0))
                                    }
                                    expenses.clear()
                                    (snapshot.get("expenses") as? List<*>)?.forEach { item ->
                                        val data = item as? Map<*, *> ?: return@forEach
                                        val title = data["title"] as? String ?: return@forEach
                                        val date = data["date"] as? String ?: return@forEach
                                        val amount = (data["amount"] as? Number)?.toDouble() ?: return@forEach
                                        expenses.add(Expense(title, date, amount))
                                    }
                                    val previouslySavedInvestmentDocuments = investments.toList()
                                    investments.clear()
                                    (snapshot.get("investments") as? List<*>)?.forEach { item ->
                                        val data = item as? Map<*, *> ?: return@forEach
                                        val title = data["title"] as? String ?: return@forEach
                                        val date = data["date"] as? String ?: return@forEach
                                        val amount = (data["amount"] as? Number)?.toDouble() ?: return@forEach
                                        val savedDocumentUrl = data["documentUrl"] as? String
                                            ?: previouslySavedInvestmentDocuments.firstOrNull { it.title == title && it.date == date && it.amount == amount }?.documentUrl
                                            ?: ""
                                        investments.add(Investment(title, date, amount,
                                            (data["returned"] as? Number)?.toDouble() ?: 0.0, savedDocumentUrl))
                                    }
                                    if (isAdmin && investments.any { it.documentUrl.isNotBlank() }) {
                                        val cloudInvestments = snapshot.get("investments") as? List<*> ?: emptyList<Any>()
                                        if (cloudInvestments.any { item -> (item as? Map<*, *>)?.get("documentUrl") == null }) saveInvestments()
                                    }
                                    fineCharges.clear()
                                    (snapshot.get("fineCharges") as? List<*>)?.forEach { item ->
                                        val data = item as? Map<*, *> ?: return@forEach
                                        val member = data["member"] as? String ?: return@forEach
                                        val date = data["date"] as? String ?: return@forEach
                                        val amount = (data["amount"] as? Number)?.toDouble() ?: return@forEach
                                        fineCharges.add(FineCharge(member, date, data["reason"] as? String ?: "", amount))
                                    }
                                    finePayments.clear()
                                    (snapshot.get("finePayments") as? List<*>)?.forEach { item ->
                                        val data = item as? Map<*, *> ?: return@forEach
                                        val member = data["member"] as? String ?: return@forEach
                                        val date = data["date"] as? String ?: return@forEach
                                        val amount = (data["amount"] as? Number)?.toDouble() ?: return@forEach
                                        finePayments.add(FinePayment(member, date, amount))
                                    }

                                    val localDeposits = JSONArray()
                                    deposits.forEach { d ->
                                        localDeposits.put(JSONObject().put("member", d.member).put("date", d.date)
                                            .put("amount", d.amount).put("period", d.period).put("fine", d.fine))
                                    }
                                    saveRecords("deposits", localDeposits)
                                    val localExpenses = JSONArray()
                                    expenses.forEach { e ->
                                        localExpenses.put(JSONObject().put("title", e.title).put("date", e.date)
                                            .put("amount", e.amount))
                                    }
                                    saveRecords("expenses", localExpenses)
                                    val localInvestments = JSONArray()
                                    investments.forEach { inv ->
                                        localInvestments.put(JSONObject().put("title", inv.title).put("date", inv.date)
                                            .put("amount", inv.amount).put("returned", inv.returned).put("documentUrl", inv.documentUrl))
                                    }
                                    saveRecords("investments", localInvestments)
                                    val localFineCharges = JSONArray()
                                    fineCharges.forEach { f -> localFineCharges.put(JSONObject().put("member", f.member).put("date", f.date).put("reason", f.reason).put("amount", f.amount)) }
                                    saveRecords("fineCharges", localFineCharges)
                                    val localFinePayments = JSONArray()
                                    finePayments.forEach { f -> localFinePayments.put(JSONObject().put("member", f.member).put("date", f.date).put("amount", f.amount)) }
                                    saveRecords("finePayments", localFinePayments)
                                    tradeRecords.clear()
                                    (snapshot.get("tradeRecords") as? List<*>)?.forEach { item ->
                                        val data = item as? Map<*, *> ?: return@forEach
                                        tradeRecords.add(TradeRecord(data["type"] as? String ?: "ক্রয়", data["item"] as? String ?: "", data["party"] as? String ?: "", data["date"] as? String ?: "", (data["quantity"] as? Number)?.toDouble() ?: 1.0, (data["unitPrice"] as? Number)?.toDouble() ?: 0.0, (data["total"] as? Number)?.toDouble() ?: 0.0, data["receiptNo"] as? String ?: ""))
                                    }
                                    val localTrades = JSONArray()
                                    tradeRecords.forEach { t -> localTrades.put(JSONObject().put("type", t.type).put("item", t.item).put("party", t.party).put("date", t.date).put("quantity", t.quantity).put("unitPrice", t.unitPrice).put("total", t.total).put("receiptNo", t.receiptNo)) }
                                    saveRecords("tradeRecords", localTrades)
                                } else if (snapshot != null && isAdmin) {
                                    syncToCloud()
                                }
                            }
                        val profileRegistration = db.collection("adminData").document("memberProfiles").addSnapshotListener { snapshot, error ->
                            if (error == null && snapshot != null) {
                                memberProfiles.clear()
                                (snapshot.get("profiles") as? List<*>)?.forEach { item ->
                                    val data = item as? Map<*, *> ?: return@forEach
                                    val member = data["member"] as? String ?: return@forEach
                                    memberProfiles.add(MemberProfile(member, data["fullName"] as? String ?: "", data["phone"] as? String ?: "", data["address"] as? String ?: "", data["memberNo"] as? String ?: "", data["joinDate"] as? String ?: "", data["bio"] as? String ?: ""))
                                }
                                val localProfiles = JSONArray()
                                memberProfiles.forEach { p -> localProfiles.put(JSONObject().put("member", p.member).put("fullName", p.fullName).put("phone", p.phone).put("address", p.address).put("memberNo", p.memberNo).put("joinDate", p.joinDate).put("bio", p.bio)) }
                                saveRecords("memberProfiles", localProfiles)
                            }
                        }
                        val approvedRegistration = db.collection("memberDocuments").addSnapshotListener { snapshot, error ->
                            if (error == null && snapshot != null) approvedDocuments = snapshot.documents.mapNotNull { doc -> doc.data?.plus("id" to doc.id) }
                        }
                        val pendingRegistration = if (isAdmin) db.collection("documentSubmissions").whereEqualTo("status", "pending")
                            .addSnapshotListener { snapshot, error ->
                                if (error == null && snapshot != null) pendingDocuments = snapshot.documents.mapNotNull { doc -> doc.data?.plus("id" to doc.id) }
                            } else null
                        val commentRegistration = db.collection("comments").orderBy("createdAt", com.google.firebase.firestore.Query.Direction.DESCENDING).limit(100)
                            .addSnapshotListener { snapshot, error ->
                                if (error == null && snapshot != null) {
                                    comments = snapshot.documents.mapNotNull { doc ->
                                        val name = doc.getString("name") ?: return@mapNotNull null
                                        val body = doc.getString("text") ?: return@mapNotNull null
                                        name to body
                                    }
                                }
                            }
                        onDispose { registration.remove(); commentRegistration.remove(); profileRegistration?.remove(); approvedRegistration.remove(); pendingRegistration?.remove() }
                    }
                }

                DisposableEffect(currentUser?.uid, isAdmin) {
                    if (currentUser != null && isAdmin) {
                        val accountListener = db.collection("users").whereEqualTo("active", false).addSnapshotListener { snapshot, error ->
                            if (error == null && snapshot != null) pendingAccountRequests = snapshot.documents.mapNotNull { doc -> doc.data?.let { doc.id to it } }
                        }
                        val depositListener = db.collection("depositSubmissions").whereEqualTo("status", "pending").addSnapshotListener { snapshot, error ->
                            if (error == null && snapshot != null) pendingDepositRequests = snapshot.documents.mapNotNull { doc -> doc.data?.let { doc.id to it } }
                        }
                        val profileListener = db.collection("users").whereEqualTo("active", true).addSnapshotListener { snapshot, error ->
                            if (error == null && snapshot != null) pendingProfileRequests = snapshot.documents.mapNotNull { doc ->
                                val data = doc.data ?: return@mapNotNull null
                                val pending = data["pendingProfile"] as? Map<*, *> ?: return@mapNotNull null
                                doc.id to (data + ("pendingProfile" to pending))
                            }
                        }
                        onDispose { accountListener.remove(); depositListener.remove(); profileListener.remove() }
                    } else {
                        pendingAccountRequests = emptyList(); pendingDepositRequests = emptyList(); pendingProfileRequests = emptyList()
                        onDispose { }
                    }
                }

                val totalDeposit = deposits.sumOf { it.amount + it.fine }
                val totalFineCharged = fineCharges.sumOf { it.amount }
                val totalFinePaid = finePayments.sumOf { it.amount }
                val totalFineDue = (totalFineCharged - totalFinePaid).coerceAtLeast(0.0)
                val totalExpense = expenses.sumOf { it.amount }
                val totalInvested = investments.sumOf { it.amount }
                val totalReturned = investments.sumOf { it.returned }
                val totalSales = tradeRecords.filter { it.type == "বিক্রয়" }.sumOf { it.total }
                val totalPurchases = tradeRecords.filter { it.type == "ক্রয়" }.sumOf { it.total }
                val cashBalance = totalDeposit + totalFinePaid + totalSales - totalPurchases - totalExpense - totalInvested + totalReturned

                if (guestMode && !guestAccessGranted) {
                    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
                        Image(painter = painterResource(id = R.drawable.udayan_logo), contentDescription = "উদয়ন লোগো", modifier = Modifier.fillMaxWidth().height(190.dp), contentScale = ContentScale.Fit)
                        Text("সদস্য প্রবেশ", style = MaterialTheme.typography.headlineLarge)
                        Text("অ্যাপের হিসাব দেখতে সদস্য পাসওয়ার্ড দিন।")
                        if (passwordLoading) Text("পাসওয়ার্ড যাচাইয়ের তথ্য লোড হচ্ছে...")
                        else if (memberPasswordHash.isBlank() || memberPasswordSalt.isBlank()) Text("এখনো সদস্য পাসওয়ার্ড সেট করা হয়নি। অ্যাডমিনকে আগে পাসওয়ার্ড সেট করতে বলুন।")
                        OutlinedTextField(value = memberPasswordInput, onValueChange = { memberPasswordInput = it }, label = { Text("সদস্য পাসওয়ার্ড") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                        Button(onClick = {
                            if (passwordLoading) passwordMessage = "অপেক্ষা করুন..."
                            else if (memberPasswordHash.isBlank() || memberPasswordSalt.isBlank()) passwordMessage = "অ্যাডমিন এখনো সদস্য পাসওয়ার্ড সেট করেননি"
                            else if (sha256Hex("$memberPasswordSalt:$memberPasswordInput") == memberPasswordHash) {
                                guestAccessGranted = true
                                memberPasswordInput = ""
                                passwordMessage = ""
                            } else passwordMessage = "পাসওয়ার্ড সঠিক নয়"
                        }, enabled = !passwordLoading && memberPasswordHash.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("প্রবেশ করুন") }
                        if (passwordMessage.isNotBlank()) Text(passwordMessage)
                        TextButton(onClick = { guestMode = false; guestAccessGranted = false; memberPasswordInput = ""; passwordMessage = "" }) { Text("অ্যাডমিন লগইনে ফিরে যান") }
                    }
                } else if (currentUser == null && !guestMode) {
                    Column(
                        Modifier.fillMaxSize().padding(24.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.udayan_logo),
                            contentDescription = "উদয়ন লোগো",
                            modifier = Modifier.fillMaxWidth().height(220.dp),
                            contentScale = ContentScale.Fit
                        )
                        Text("উদয়ন", style = MaterialTheme.typography.headlineLarge)
                        Text(if (showRegister) "সদস্য অ্যাকাউন্ট তৈরি" else "Gmail লগইন", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(16.dp))
                        if (!showRegister) {
                            OutlinedTextField(loginEmail, { loginEmail = it }, label = { Text("Gmail ঠিকানা") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            OutlinedTextField(loginPassword, { loginPassword = it }, label = { Text("পাসওয়ার্ড") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = {
                                if (loginEmail.isBlank() || loginPassword.isBlank()) authMessage = "Gmail ও পাসওয়ার্ড দিন"
                                else {
                                    authLoading = true; authMessage = ""
                                    auth.signInWithEmailAndPassword(loginEmail.trim(), loginPassword).addOnCompleteListener { task ->
                                        authLoading = false
                                        if (task.isSuccessful) {
                                            val user = auth.currentUser
                                            if (user?.uid == adminUid) { isAdmin = true; currentUser = user; authMessage = "" }
                                            else if (user != null) db.collection("users").document(user.uid).get().addOnSuccessListener { doc ->
                                                if (doc.getBoolean("active") == true && !doc.getString("memberName").isNullOrBlank()) {
                                                    isAdmin = false; currentUser = user; currentMemberName = doc.getString("memberName") ?: ""
                                                    profileFullName = doc.getString("fullName") ?: currentMemberName
                                                    profilePhone = doc.getString("phone") ?: ""; profileAddress = doc.getString("address") ?: ""
                                                    profileMemberNo = doc.getString("memberNo") ?: ""; profileJoinDate = doc.getString("joinDate") ?: ""; profileBio = doc.getString("bio") ?: ""; profilePending = doc.get("pendingProfile") != null
                                                    authMessage = ""
                                                } else { auth.signOut(); authMessage = "আপনার অ্যাকাউন্ট এখনো অ্যাডমিন অনুমোদন করেননি" }
                                            }.addOnFailureListener { auth.signOut(); authMessage = "সদস্য অনুমতি যাচাই করা যায়নি" }
                                            else authMessage = "লগইন করা যায়নি"
                                        } else authMessage = "লগইন ব্যর্থ: Gmail বা পাসওয়ার্ড পরীক্ষা করুন"
                                    }
                                }
                            }, enabled = !authLoading, modifier = Modifier.fillMaxWidth()) { Text(if (authLoading) "অপেক্ষা করুন..." else "লগইন") }
                            OutlinedButton(onClick = { showRegister = true; authMessage = "" }, modifier = Modifier.fillMaxWidth()) { Text("নতুন সদস্য অ্যাকাউন্ট তৈরি করুন") }
                        } else {
                            Text("আপনার বিদ্যমান সদস্য নাম নির্বাচন করুন")
                            Box {
                                OutlinedButton(onClick = { registerMemberMenu = true }, modifier = Modifier.fillMaxWidth()) { Text(registerMember.ifBlank { "সদস্য নির্বাচন করুন" }) }
                                DropdownMenu(expanded = registerMemberMenu, onDismissRequest = { registerMemberMenu = false }) {
                                    memberData.forEach { m -> DropdownMenuItem(text = { Text(m) }, onClick = { registerMember = m; registerMemberMenu = false }) }
                                }
                            }
                            OutlinedTextField(registerEmail, { registerEmail = it }, label = { Text("Gmail ঠিকানা") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            OutlinedTextField(registerPassword, { registerPassword = it }, label = { Text("পাসওয়ার্ড (কমপক্ষে ৬ অক্ষর)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            OutlinedTextField(registerConfirmPassword, { registerConfirmPassword = it }, label = { Text("পাসওয়ার্ড আবার লিখুন") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            Button(onClick = {
                                when {
                                    registerMember.isBlank() -> authMessage = "সদস্য নির্বাচন করুন"
                                    !registerEmail.trim().lowercase().endsWith("@gmail.com") -> authMessage = "সঠিক @gmail.com ঠিকানা দিন"
                                    registerPassword.length < 6 -> authMessage = "পাসওয়ার্ড কমপক্ষে ৬ অক্ষরের হতে হবে"
                                    registerPassword != registerConfirmPassword -> authMessage = "দুই পাসওয়ার্ড মিলছে না"
                                    else -> {
                                        authLoading = true; authMessage = ""
                                        auth.createUserWithEmailAndPassword(registerEmail.trim(), registerPassword).addOnCompleteListener { task ->
                                            val user = auth.currentUser
                                            if (!task.isSuccessful || user == null) { authLoading = false; authMessage = "অ্যাকাউন্ট তৈরি হয়নি: " + (task.exception?.localizedMessage ?: "আবার চেষ্টা করুন") }
                                            else db.collection("users").document(user.uid).set(mapOf("email" to registerEmail.trim(), "requestedMember" to registerMember, "active" to false, "createdAt" to System.currentTimeMillis()))
                                                .addOnSuccessListener { auth.signOut(); authLoading = false; showRegister = false; registerPassword = ""; registerConfirmPassword = ""; authMessage = "আবেদন জমা হয়েছে। অ্যাডমিন অনুমোদনের পর লগইন করতে পারবেন।" }
                                                .addOnFailureListener { auth.signOut(); authLoading = false; authMessage = "আবেদন সংরক্ষণ হয়নি: " + it.localizedMessage }
                                        }
                                    }
                                }
                            }, enabled = !authLoading, modifier = Modifier.fillMaxWidth()) { Text(if (authLoading) "তৈরি হচ্ছে..." else "অনুমোদনের জন্য আবেদন করুন") }
                            OutlinedButton(onClick = { showRegister = false; authMessage = "" }, modifier = Modifier.fillMaxWidth()) { Text("লগইনে ফিরে যান") }
                        }
                        if (authMessage.isNotBlank()) Text(authMessage)
                        Spacer(Modifier.height(12.dp))
                        Text("সদস্যরা Gmail দিয়ে নিবন্ধন করে অ্যাডমিন অনুমোদনের পর প্রবেশ করতে পারবেন।")
                    }
                } else {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding().padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 20.dp)
                ) {
                    Text("উদয়ন", style = MaterialTheme.typography.headlineLarge)
                    Text(if (isAdmin) "Admin অ্যাকাউন্ট" else "সদস্য — শুধু দেখার অনুমতি")
                    if (currentUser != null) {
                        TextButton(onClick = {
                            auth.signOut()
                            currentUser = null
                            guestMode = false
                            isAdmin = false
                            page = "home"
                        }) { Text("লগআউট") }
                    } else {
                        TextButton(onClick = { guestMode = false; page = "home" }) { Text("অ্যাডমিন লগইন") }
                    }
                    Text("আয়-ব্যয় ও সদস্য হিসাব")
                    Spacer(Modifier.height(10.dp))

                    // Admin and members see the same 11 navigation features.
                    val menuItems = listOf(
                        "home" to "হোম", "deposit" to "চাঁদা", "fines" to "জরিমানা",
                        "members" to "সদস্য", "profile" to "প্রোফাইল", "documents" to "ডকুমেন্ট",
                        "expense" to "খরচ", "settings" to "সেটিংস", "investment" to "বিনিয়োগ",
                        "trade" to "ক্রয়-বিক্রয়", "report" to "রিপোর্ট"
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        menuItems.chunked(3).forEach { rowItems ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                rowItems.forEach { item ->
                                    TextButton(
                                        onClick = { page = item.first },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(item.second, maxLines = 1)
                                    }
                                }
                                repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }

                    HorizontalDivider()
                    Spacer(Modifier.height(10.dp))

                    when (page) {
                        "settings" -> {
                            Text("সদস্য পাসওয়ার্ড সেটিংস", style = MaterialTheme.typography.titleLarge)
                            if (isAdmin) {
                            Text("সব সাধারণ সদস্য একই পাসওয়ার্ড ব্যবহার করবেন। অন্তত ৮ অক্ষরের পাসওয়ার্ড দিন।")
                            OutlinedTextField(value = newMemberPassword, onValueChange = { newMemberPassword = it }, label = { Text("নতুন সদস্য পাসওয়ার্ড") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            OutlinedTextField(value = confirmMemberPassword, onValueChange = { confirmMemberPassword = it }, label = { Text("পাসওয়ার্ড আবার লিখুন") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            Button(onClick = {
                                when {
                                    newMemberPassword.length < 8 -> message = "কমপক্ষে ৮ অক্ষরের পাসওয়ার্ড দিন"
                                    newMemberPassword != confirmMemberPassword -> message = "দুটি পাসওয়ার্ড মিলছে না"
                                    else -> {
                                        val saltBytes = ByteArray(16)
                                        SecureRandom().nextBytes(saltBytes)
                                        val salt = saltBytes.joinToString("") { "%02x".format(it) }
                                        val hash = sha256Hex("$salt:$newMemberPassword")
                                        db.collection("appData").document("ledger")
                                            .update(mapOf("memberPasswordSalt" to salt, "memberPasswordHash" to hash))
                                            .addOnSuccessListener {
                                                memberPasswordSalt = salt; memberPasswordHash = hash
                                                newMemberPassword = ""; confirmMemberPassword = ""
                                                message = "সদস্য পাসওয়ার্ড পরিবর্তন হয়েছে"
                                            }
                                            .addOnFailureListener { message = "পাসওয়ার্ড সংরক্ষণ হয়নি: ${it.localizedMessage}" }
                                    }
                                }
                            }, modifier = Modifier.fillMaxWidth()) { Text("পাসওয়ার্ড সংরক্ষণ করুন") }
                            if (message.isNotBlank()) Text(message)

                            HorizontalDivider(Modifier.padding(vertical = 16.dp))
                            Text("অ্যাডমিন লগইন পাসওয়ার্ড পরিবর্তন", style = MaterialTheme.typography.titleMedium)
                            Text("বর্তমান অ্যাডমিন পাসওয়ার্ড দিয়ে যাচাই করে নতুন পাসওয়ার্ড সেট করুন।")
                            OutlinedTextField(
                                value = currentAdminPassword,
                                onValueChange = { currentAdminPassword = it },
                                label = { Text("বর্তমান অ্যাডমিন পাসওয়ার্ড") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = newAdminPassword,
                                onValueChange = { newAdminPassword = it },
                                label = { Text("নতুন অ্যাডমিন পাসওয়ার্ড (কমপক্ষে ৬ অক্ষর)") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = confirmAdminPassword,
                                onValueChange = { confirmAdminPassword = it },
                                label = { Text("নতুন পাসওয়ার্ড আবার লিখুন") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            Button(
                                onClick = {
                                    val user = auth.currentUser
                                    when {
                                        user == null || user.uid != adminUid -> adminPasswordMessage = "শুধু লগইন করা অ্যাডমিন এই পাসওয়ার্ড পরিবর্তন করতে পারবেন"
                                        user.email.isNullOrBlank() -> adminPasswordMessage = "অ্যাডমিন অ্যাকাউন্টের ইমেইল পাওয়া যায়নি"
                                        currentAdminPassword.isBlank() -> adminPasswordMessage = "বর্তমান পাসওয়ার্ড লিখুন"
                                        newAdminPassword.length < 6 -> adminPasswordMessage = "নতুন পাসওয়ার্ড কমপক্ষে ৬ অক্ষরের হতে হবে"
                                        newAdminPassword != confirmAdminPassword -> adminPasswordMessage = "নতুন পাসওয়ার্ড দুটি মিলছে না"
                                        else -> {
                                            adminPasswordLoading = true
                                            adminPasswordMessage = ""
                                            val credential = EmailAuthProvider.getCredential(user.email!!, currentAdminPassword)
                                            user.reauthenticate(credential).addOnCompleteListener { reauthTask ->
                                                if (!reauthTask.isSuccessful) {
                                                    adminPasswordLoading = false
                                                    adminPasswordMessage = "বর্তমান পাসওয়ার্ড সঠিক নয় অথবা যাচাই করা যায়নি"
                                                } else {
                                                    user.updatePassword(newAdminPassword).addOnCompleteListener { updateTask ->
                                                        adminPasswordLoading = false
                                                        if (updateTask.isSuccessful) {
                                                            currentAdminPassword = ""
                                                            newAdminPassword = ""
                                                            confirmAdminPassword = ""
                                                            adminPasswordMessage = "অ্যাডমিন পাসওয়ার্ড সফলভাবে পরিবর্তন হয়েছে"
                                                        } else {
                                                            adminPasswordMessage = "পাসওয়ার্ড পরিবর্তন হয়নি: ${updateTask.exception?.localizedMessage ?: "আবার চেষ্টা করুন"}"
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                },
                                enabled = !adminPasswordLoading,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(if (adminPasswordLoading) "পরিবর্তন হচ্ছে..." else "অ্যাডমিন পাসওয়ার্ড পরিবর্তন করুন") }
                            if (adminPasswordMessage.isNotBlank()) Text(adminPasswordMessage)
                            Text("নোট: এটি Firebase অ্যাডমিন লগইন পাসওয়ার্ড পরিবর্তন করবে। নতুন পাসওয়ার্ড দিয়ে পরবর্তীবার লগইন করবেন।")
                            Text("সদস্য পাসওয়ার্ড সেটিংস আলাদা; সেটি পরিবর্তন করলে অ্যাডমিন লগইন পাসওয়ার্ড বদলাবে না।")
                            Text("নোট: এটি অ্যাপের প্রবেশ-নিয়ন্ত্রণ; Firebase-এর পাবলিক হিসাবের ডেটা সরাসরি সুরক্ষিত করে না। ব্যক্তিগত NID/ডকুমেন্ট এখানে রাখবেন না।")
                            } else {
                                Text("এই সেটিংস শুধু এডমিন পরিবর্তন করতে পারবেন।")
                            }
                        }

                        "home" -> {
                            Text("ড্যাশবোর্ড", style = MaterialTheme.typography.titleLarge)
                            Spacer(Modifier.height(12.dp))
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(16.dp)) {
                                    Text("মোট সদস্য: ${memberData.size} জন")
                                    Text("মাসিক চাঁদার লক্ষ্য: ${money(memberData.size * 5000.0)}")
                                    Text("মোট চাঁদা জমা: ${money(totalDeposit)}")
                                    Text("মোট জরিমানা ধার্য: ${money(totalFineCharged)}")
                                    Text("জরিমানা আদায়: ${money(totalFinePaid)}")
                                    Text("জরিমানা বাকি: ${money(totalFineDue)}")
                                    Text("মোট খরচ: ${money(totalExpense)}")
                                    Text("মোট বিনিয়োগ: ${money(totalInvested)}")
                                    Text("বিনিয়োগ থেকে ফেরত: ${money(totalReturned)}")
                                    Text("বর্তমান নগদ ব্যালেন্স: ${money(cashBalance)}")
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            Text("মোট জমা ও খরচের তথ্য ফোনে সংরক্ষিত থাকবে।")
                            Text("সদস্যদের মাসিক চাঁদা জনপ্রতি ৫,০০০ টাকা।")
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://chat.whatsapp.com/LiHe4wOV82BGwQFYM3ncLf?s=cl&p=a&iam=2")))
                            }, modifier = Modifier.fillMaxWidth()) { Text("WhatsApp গ্রুপে যোগ দিন") }
                            Spacer(Modifier.height(12.dp))
                            Text("সদস্যদের মন্তব্য", style = MaterialTheme.typography.titleLarge)
                            OutlinedTextField(commentName, { commentName = it }, label = { Text("আপনার নাম") }, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(commentText, { commentText = it }, label = { Text("মন্তব্য লিখুন") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                            Button(onClick = {
                                if (commentName.isNotBlank() && commentText.isNotBlank()) {
                                    db.collection("comments").add(mapOf("name" to commentName.trim(), "text" to commentText.trim(), "createdAt" to System.currentTimeMillis()))
                                        .addOnSuccessListener { commentText = ""; message = "মন্তব্য পাঠানো হয়েছে" }
                                        .addOnFailureListener { message = "মন্তব্য পাঠানো যায়নি: " + it.localizedMessage }
                                } else message = "নাম ও মন্তব্য লিখুন"
                            }, modifier = Modifier.fillMaxWidth()) { Text("মন্তব্য পাঠান") }
                            if (message.isNotBlank()) Text(message)
                            comments.forEach { item ->
                                Card(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                                    Column(Modifier.padding(10.dp)) {
                                        Text(item.first, style = MaterialTheme.typography.titleSmall)
                                        Text(item.second)
                                    }
                                }
                            }
                        }

                        "deposit" -> {
                            Text("চাঁদা জমা", style = MaterialTheme.typography.titleLarge)
                            if (isAdmin && pendingDepositRequests.isNotEmpty()) {
                                Text("সদস্যদের জমা অনুমোদনের অপেক্ষায়", style = MaterialTheme.typography.titleMedium)
                                pendingDepositRequests.forEach { req ->
                                    val d = req.second
                                    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                        Column(Modifier.padding(10.dp)) {
                                            Text((d["memberName"] as? String ?: "সদস্য") + " | " + (d["date"] as? String ?: "") + " | " + money((d["amount"] as? Number)?.toDouble() ?: 0.0))
                                            TextButton(onClick = {
                                                val member = d["memberName"] as? String ?: ""; val date = d["date"] as? String ?: ""; val amount = (d["amount"] as? Number)?.toDouble() ?: 0.0
                                                if (member in memberData && amount > 0 && date.length == 10) {
                                                    val submissionRef = db.collection("depositSubmissions").document(req.first)
                                                    db.runTransaction { transaction ->
                                                        val submission = transaction.get(submissionRef)
                                                        if (submission.getString("status") != "pending") return@runTransaction false
                                                        transaction.update(submissionRef, mapOf("status" to "approved", "reviewedAt" to System.currentTimeMillis()))
                                                        true
                                                    }.addOnSuccessListener { approved ->
                                                        if (approved) {
                                                            deposits.add(Deposit(member, date, amount))
                                                            saveDeposits()
                                                            memberDepositMessage = "$member-এর জমা অনুমোদিত হয়েছে"
                                                        } else memberDepositMessage = "এই জমাটি আগে অনুমোদিত বা বাতিল করা হয়েছে"
                                                    }.addOnFailureListener { memberDepositMessage = "অনুমোদন ব্যর্থ: " + it.localizedMessage }
                                                } else memberDepositMessage = "জমার তথ্য সঠিক নয়"
                                            }) { Text("অনুমোদন করে হিসাবে যোগ করুন") }
                                            TextButton(onClick = { db.collection("depositSubmissions").document(req.first).update(mapOf("status" to "rejected", "reviewedAt" to System.currentTimeMillis())) }) { Text("বাতিল করুন") }
                                        }
                                    }
                                }
                            }
if (isAdmin) {
                            Text("সদস্য নির্বাচন করুন")
                            Box {
                                OutlinedButton(onClick = { memberMenu = true }) {
                                    Text(selectedMember.ifBlank { "সদস্য নির্বাচন" })
                                }
                                DropdownMenu(expanded = memberMenu, onDismissRequest = { memberMenu = false }) {
                                    memberData.forEach { m ->
                                        DropdownMenuItem(text = { Text(m) }, onClick = {
                                            selectedMember = m
                                            memberMenu = false
                                        })
                                    }
                                }
                            }
                            OutlinedTextField(depositDate, { depositDate = it },
                                label = { Text("তারিখ (yyyy-MM-dd)") }, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(depositAmount, { depositAmount = it },
                                label = { Text("টাকার পরিমাণ") }, modifier = Modifier.fillMaxWidth())
                            Button(onClick = {
                                val amount = depositAmount.toDoubleOrNull()
                                if (selectedMember.isNotBlank() && amount != null && amount > 0 &&
                                    depositDate.length == 10) {
                                    val record = Deposit(selectedMember, depositDate, amount)
                                    if (editingDepositIndex >= 0 && editingDepositIndex < deposits.size) deposits[editingDepositIndex] = record else deposits.add(record)
                                    editingDepositIndex = -1; saveDeposits(); depositAmount = ""; message = "চাঁদার হিসাব সংরক্ষণ হয়েছে"
                                } else message = "সদস্য, সঠিক তারিখ ও টাকার পরিমাণ দিন"
                            }, modifier = Modifier.fillMaxWidth()) { Text("জমা সংরক্ষণ") }
                            Text(message)
                            Spacer(Modifier.height(8.dp))
} else if (currentUser != null && currentMemberName.isNotBlank()) {
                            Text("নিজের চাঁদা জমার তথ্য দিন")
                            OutlinedTextField(memberDepositDate, { memberDepositDate = it }, label = { Text("তারিখ (yyyy-MM-dd)") }, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(memberDepositAmount, { memberDepositAmount = it }, label = { Text("টাকার পরিমাণ") }, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(memberDepositNote, { memberDepositNote = it }, label = { Text("বিবরণ (ঐচ্ছিক)") }, modifier = Modifier.fillMaxWidth())
                            Button(onClick = {
                                val amount = memberDepositAmount.toDoubleOrNull()
                                if (amount == null || amount <= 0 || memberDepositDate.length != 10) memberDepositMessage = "সঠিক তারিখ ও টাকার পরিমাণ দিন"
                                else db.collection("depositSubmissions").add(mapOf("uid" to currentUser!!.uid, "memberName" to currentMemberName, "date" to memberDepositDate, "amount" to amount, "note" to memberDepositNote.trim().take(200), "status" to "pending", "createdAt" to System.currentTimeMillis()))
                                    .addOnSuccessListener { memberDepositAmount = ""; memberDepositNote = ""; memberDepositMessage = "জমা অ্যাডমিনের অনুমোদনের জন্য পাঠানো হয়েছে" }
                                    .addOnFailureListener { memberDepositMessage = "জমা পাঠানো যায়নি: " + it.localizedMessage }
                            }, modifier = Modifier.fillMaxWidth()) { Text("অনুমোদনের জন্য জমা পাঠান") }
                            if (memberDepositMessage.isNotBlank()) Text(memberDepositMessage)
}
                            Text("সাম্প্রতিক জমা")
                            deposits.toList().asReversed().forEach { d ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("${d.date} | ${d.member} | ${money(d.amount)}" + if (d.fine > 0) " | জরিমানা ${money(d.fine)}" else "", modifier = Modifier.weight(1f))
                                    if (isAdmin) {
                                        TextButton(onClick = { editingDepositIndex = deposits.indexOf(d); selectedMember = d.member; depositDate = d.date; depositAmount = d.amount.toString() }) { Text("সম্পাদনা") }
                                        TextButton(onClick = { deposits.remove(d); if (editingDepositIndex >= deposits.size) editingDepositIndex = -1; saveDeposits(); message = "চাঁদার হিসাব মুছে ফেলা হয়েছে" }) { Text("মুছুন", color = MaterialTheme.colorScheme.error) }
                                    }
                                }
                                HorizontalDivider()
                            }
                        }

                        "fines" -> {
                            Text("জরিমানা ব্যবস্থাপনা", style = MaterialTheme.typography.titleLarge)
                            if (isAdmin) {
                            Text("সদস্য নির্বাচন করুন")
                            Box {
                                OutlinedButton(onClick = { memberMenu = true }) { Text(selectedMember.ifBlank { "সদস্য নির্বাচন" }) }
                                DropdownMenu(expanded = memberMenu, onDismissRequest = { memberMenu = false }) {
                                    memberData.forEach { m -> DropdownMenuItem(text = { Text(m) }, onClick = { selectedMember = m; memberMenu = false }) }
                                }
                            }
                            OutlinedTextField(fineDate, { fineDate = it }, label = { Text("তারিখ (yyyy-MM-dd)") }, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(fineReason, { fineReason = it }, label = { Text("জরিমানার কারণ") }, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(fineAmount, { fineAmount = it }, label = { Text("জরিমানার পরিমাণ") }, modifier = Modifier.fillMaxWidth())
                            Button(onClick = {
                                val amount = fineAmount.toDoubleOrNull()
                                if (selectedMember.isNotBlank() && fineReason.isNotBlank() && amount != null && amount > 0 && fineDate.length == 10) {
                                    val updated = FineCharge(selectedMember, fineDate, fineReason.trim(), amount)
                                    if (editingFineIndex >= 0 && editingFineIndex < fineCharges.size) {
                                        fineCharges[editingFineIndex] = updated
                                        message = "জরিমানার তথ্য পরিবর্তন হয়েছে"
                                    } else {
                                        fineCharges.add(updated)
                                        message = "জরিমানা ধার্য সংরক্ষণ হয়েছে"
                                    }
                                    saveFines(); fineAmount = ""; fineReason = ""; fineDate = dateNow(); editingFineIndex = -1
                                } else message = "সদস্য, কারণ, সঠিক তারিখ ও পরিমাণ দিন"
                            }, modifier = Modifier.fillMaxWidth()) { Text(if (editingFineIndex >= 0) "পরিবর্তন সংরক্ষণ করুন" else "জরিমানা ধার্য করুন") }
                            if (editingFineIndex >= 0) {
                                TextButton(onClick = { editingFineIndex = -1; fineDate = dateNow(); fineReason = ""; fineAmount = "" }) { Text("সম্পাদনা বাতিল") }
                            }
                            Spacer(Modifier.height(12.dp))
                            Text("জরিমানা আদায়", style = MaterialTheme.typography.titleMedium)
                            val memberCharged = fineCharges.filter { it.member == selectedMember }.sumOf { it.amount }
                            val memberPaid = finePayments.filter { it.member == selectedMember }.sumOf { it.amount }
                            val memberDue = (memberCharged - memberPaid).coerceAtLeast(0.0)
                            Text("$selectedMember — মোট ধার্য: ${money(memberCharged)} | আদায়: ${money(memberPaid)} | বাকি: ${money(memberDue)}")
                            OutlinedTextField(finePaymentAmount, { finePaymentAmount = it }, label = { Text("আদায়ের পরিমাণ") }, modifier = Modifier.fillMaxWidth())
                            Button(onClick = {
                                val amount = finePaymentAmount.toDoubleOrNull()
                                if (selectedMember.isNotBlank() && amount != null && amount > 0 && amount <= memberDue) {
                                    finePayments.add(FinePayment(selectedMember, dateNow(), amount)); saveFines(); finePaymentAmount = ""; message = "জরিমানা আদায় সংরক্ষণ হয়েছে"
                                } else message = if (memberDue <= 0) "এই সদস্যের কোনো জরিমানা বাকি নেই" else "সঠিক পরিমাণ দিন; বাকি জরিমানার বেশি আদায় দেখানো যাবে না"
                            }, modifier = Modifier.fillMaxWidth()) { Text("জরিমানা আদায় সংরক্ষণ") }
                            if (message.isNotBlank()) Text(message)
                            Spacer(Modifier.height(12.dp))
}
                            Text("সদস্যভিত্তিক জরিমানা হিসাব", style = MaterialTheme.typography.titleMedium)
                            memberData.forEach { m ->
                                val charged = fineCharges.filter { it.member == m }.sumOf { it.amount }
                                val paid = finePayments.filter { it.member == m }.sumOf { it.amount }
                                if (charged > 0 || paid > 0) Text("$m | ধার্য ${money(charged)} | আদায় ${money(paid)} | বাকি ${money((charged - paid).coerceAtLeast(0.0))}")
                            }
                            Spacer(Modifier.height(8.dp))
                            Text("জরিমানা ধার্যের তালিকা")
                            fineCharges.indices.reversed().forEach { index ->
                                val f = fineCharges[index]
                                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                    Column(Modifier.padding(10.dp)) {
                                        Text("${f.date} | ${f.member}", style = MaterialTheme.typography.titleSmall)
                                        Text("${f.reason} | ${money(f.amount)}")
                                        if (isAdmin) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                OutlinedButton(onClick = {
                                                    editingFineIndex = index
                                                    selectedMember = f.member
                                                    fineDate = f.date
                                                    fineReason = f.reason
                                                    fineAmount = f.amount.toString()
                                                }) { Text("সম্পাদনা") }
                                                OutlinedButton(onClick = { fineCharges.removeAt(index); editingFineIndex = -1; saveFines(); message = "জরিমানার হিসাব মুছে ফেলা হয়েছে" }) { Text("মুছুন", color = MaterialTheme.colorScheme.error) }
                                            }
                                        }
                                    }
                                }
                            }
                            Text("জরিমানা আদায়ের তালিকা")
                            finePayments.indices.reversed().forEach { index ->
                                val f = finePayments[index]
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("${f.date} | ${f.member} | ${money(f.amount)}", modifier = Modifier.weight(1f))
                                    if (isAdmin) TextButton(onClick = { finePayments.removeAt(index); saveFines(); message = "জরিমানা আদায়ের হিসাব মুছে ফেলা হয়েছে" }) { Text("মুছুন", color = MaterialTheme.colorScheme.error) }
                                }
                            }
                        }

                        "trade" -> {
                            Text("ক্রয়-বিক্রয় ও রশিদ", style = MaterialTheme.typography.titleLarge)
if (isAdmin) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { tradeType = "ক্রয়" }) { Text(if (tradeType == "ক্রয়") "✓ ক্রয়" else "ক্রয়") }
                                OutlinedButton(onClick = { tradeType = "বিক্রয়" }) { Text(if (tradeType == "বিক্রয়") "✓ বিক্রয়" else "বিক্রয়") }
                            }
                            OutlinedTextField(tradeItem, { tradeItem = it }, label = { Text("পণ্য/সেবার বিবরণ") }, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(tradeParty, { tradeParty = it }, label = { Text(if (tradeType == "ক্রয়") "বিক্রেতা/দোকানের নাম" else "ক্রেতার নাম") }, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(tradeDate, { tradeDate = it }, label = { Text("তারিখ (yyyy-MM-dd)") }, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(tradeQuantity, { tradeQuantity = it }, label = { Text("পরিমাণ") }, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(tradeUnitPrice, { tradeUnitPrice = it }, label = { Text("প্রতি এককের দাম") }, modifier = Modifier.fillMaxWidth())
                            val qtyPreview = tradeQuantity.toDoubleOrNull() ?: 0.0
                            val pricePreview = tradeUnitPrice.toDoubleOrNull() ?: 0.0
                            Text("মোট: ${money(qtyPreview * pricePreview)}")
                            Button(onClick = {
                                val qty = tradeQuantity.toDoubleOrNull()
                                val price = tradeUnitPrice.toDoubleOrNull()
                                if (tradeItem.isBlank() || tradeParty.isBlank() || tradeDate.length != 10 || qty == null || qty <= 0 || price == null || price <= 0) {
                                    message = "পণ্য, পক্ষের নাম, তারিখ, পরিমাণ ও সঠিক দাম দিন"
                                } else {
                                    val receiptNo = "UD-${System.currentTimeMillis()}"
                                    tradeRecords.add(TradeRecord(tradeType, tradeItem.trim(), tradeParty.trim(), tradeDate, qty, price, qty * price, receiptNo))
                                    saveTradeRecords()
                                    tradeItem = ""; tradeParty = ""; tradeQuantity = "1"; tradeUnitPrice = ""
                                    message = "হিসাব সংরক্ষিত হয়েছে। রশিদ নম্বর: $receiptNo"
                                }
                            }, modifier = Modifier.fillMaxWidth()) { Text(if (tradeType == "ক্রয়") "ক্রয়ের হিসাব সংরক্ষণ" else "বিক্রয়ের হিসাব সংরক্ষণ") }
}
                            Text("মোট ক্রয়: ${money(totalPurchases)} | মোট বিক্রয়: ${money(totalSales)}")
                            if (message.isNotBlank()) Text(message)
                            Text("সাম্প্রতিক ক্রয়-বিক্রয়", style = MaterialTheme.typography.titleMedium)
                            tradeRecords.toList().asReversed().forEach { record ->
                                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                    Column(Modifier.padding(10.dp)) {
                                        Text("${record.type} — ${record.item}", style = MaterialTheme.typography.titleSmall)
                                        Text("${record.date} | ${record.party}")
                                        Text("পরিমাণ: ${record.quantity} × ${money(record.unitPrice)} = ${money(record.total)}")
                                        Text("রশিদ: ${record.receiptNo}")
                                        if (isAdmin) TextButton(onClick = { tradeRecords.remove(record); saveTradeRecords(); message = "ক্রয়-বিক্রয়ের হিসাব মুছে ফেলা হয়েছে" }) { Text("হিসাব মুছুন", color = MaterialTheme.colorScheme.error) }
                                        OutlinedButton(onClick = {
                                            try {
                                                val fileName = exportTradeReceipt(context, record)
                                                Toast.makeText(context, "PDF রশিদ তৈরি হয়েছে: $fileName", Toast.LENGTH_LONG).show()
                                            } catch (e: Exception) {
                                                Toast.makeText(context, "রশিদ তৈরি হয়নি: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                                            }
                                        }) { Text("PDF রশিদ তৈরি") }
                                    }
                                }
                            }
                        }

                        "profile" -> {
                            Text("সদস্যদের ব্যক্তিগত প্রোফাইল", style = MaterialTheme.typography.titleLarge)
                            if (isAdmin) {
                                if (pendingProfileRequests.isNotEmpty()) {
                                Text("সদস্যদের প্রোফাইল পরিবর্তনের আবেদন", style = MaterialTheme.typography.titleMedium)
                                pendingProfileRequests.forEach { request ->
                                    val data = request.second
                                    val pending = data["pendingProfile"] as? Map<*, *> ?: emptyMap<Any, Any>()
                                    val memberName = data["memberName"] as? String ?: "সদস্য"
                                    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                        Column(Modifier.padding(10.dp)) {
                                            Text(memberName, style = MaterialTheme.typography.titleMedium)
                                            Text(data["email"] as? String ?: "")
                                            Text("নাম: " + (pending["fullName"] as? String ?: ""))
                                            Text("মোবাইল: " + (pending["phone"] as? String ?: ""))
                                            Text("ঠিকানা: " + (pending["address"] as? String ?: ""))
                                            Button(onClick = {
                                                val approved = mapOf(
                                                    "fullName" to (pending["fullName"] as? String ?: ""),
                                                    "phone" to (pending["phone"] as? String ?: ""),
                                                    "address" to (pending["address"] as? String ?: ""),
                                                    "memberNo" to (pending["memberNo"] as? String ?: ""),
                                                    "joinDate" to (pending["joinDate"] as? String ?: ""),
                                                    "bio" to (pending["bio"] as? String ?: "")
                                                )
                                                db.collection("users").document(request.first).update(approved + mapOf("pendingProfile" to com.google.firebase.firestore.FieldValue.delete()))
                                                    .addOnSuccessListener {
                                                        val profile = MemberProfile(memberName, approved["fullName"] as String, approved["phone"] as String, approved["address"] as String, approved["memberNo"] as String, approved["joinDate"] as String, approved["bio"] as String)
                                                        val index = memberProfiles.indexOfFirst { it.member == memberName }
                                                        if (index >= 0) memberProfiles[index] = profile else memberProfiles.add(profile)
                                                        saveMemberProfiles()
                                                        message = "$memberName-এর প্রোফাইল অনুমোদিত হয়েছে"
                                                    }
                                                    .addOnFailureListener { message = "অনুমোদন ব্যর্থ: " + it.localizedMessage }
                                            }, modifier = Modifier.fillMaxWidth()) { Text("প্রোফাইল অনুমোদন করুন") }
                                        }
                                    }
                                }
                            }
                                 Text("প্রোফাইল সম্পাদনার জন্য সদস্য নির্বাচন করুন")
                                Box {
                                    OutlinedButton(onClick = { memberMenu = true }) { Text(selectedMember.ifBlank { "সদস্য নির্বাচন" }) }
                                    DropdownMenu(expanded = memberMenu, onDismissRequest = { memberMenu = false }) {
                                        memberData.forEach { m ->
                                            DropdownMenuItem(text = { Text(m) }, onClick = {
                                                selectedMember = m; memberMenu = false
                                                val p = memberProfiles.firstOrNull { it.member == m }
                                                profileFullName = p?.fullName ?: m
                                                profilePhone = p?.phone ?: ""
                                                profileAddress = p?.address ?: ""
                                                profileMemberNo = p?.memberNo ?: ""
                                                profileJoinDate = p?.joinDate ?: ""
                                                profileBio = p?.bio ?: ""
                                            })
                                        }
                                    }
                                }
                                if (profileFullName.isBlank() && selectedMember.isNotBlank()) profileFullName = selectedMember
                                OutlinedTextField(profileFullName, { profileFullName = it }, label = { Text("পূর্ণ নাম") }, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(profilePhone, { profilePhone = it }, label = { Text("মোবাইল নম্বর") }, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(profileAddress, { profileAddress = it }, label = { Text("ঠিকানা") }, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(profileMemberNo, { profileMemberNo = it }, label = { Text("সদস্য নম্বর") }, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(profileJoinDate, { profileJoinDate = it }, label = { Text("যোগদানের তারিখ") }, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(profileBio, { profileBio = it }, label = { Text("সংক্ষিপ্ত পরিচিতি") }, modifier = Modifier.fillMaxWidth())
                                Button(onClick = {
                                    if (selectedMember.isBlank() || profileFullName.isBlank()) message = "সদস্য ও পূর্ণ নাম দিন"
                                    else {
                                        val p = MemberProfile(selectedMember, profileFullName.trim(), profilePhone.trim(), profileAddress.trim(), profileMemberNo.trim(), profileJoinDate.trim(), profileBio.trim())
                                        val index = memberProfiles.indexOfFirst { it.member == selectedMember }
                                        if (index >= 0) memberProfiles[index] = p else memberProfiles.add(p)
                                        saveMemberProfiles()
                                        message = "সদস্যের প্রোফাইল সংরক্ষণ হয়েছে"
                                    }
                                }, modifier = Modifier.fillMaxWidth()) { Text("প্রোফাইল সংরক্ষণ") }
                                if (message.isNotBlank()) Text(message)
                            }
                            if (!isAdmin && currentUser != null && currentMemberName.isNotBlank()) {
                                Text("নিজের প্রোফাইল সম্পাদনা", style = MaterialTheme.typography.titleMedium)
                                Text("সদস্য: " + currentMemberName)
                                 if (profilePending) Text("আপনার প্রোফাইল পরিবর্তনের আবেদন Admin-এর অনুমোদনের অপেক্ষায় আছে।")
                                OutlinedTextField(profileFullName, { profileFullName = it }, label = { Text("পূর্ণ নাম") }, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(profilePhone, { profilePhone = it }, label = { Text("মোবাইল নম্বর") }, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(profileAddress, { profileAddress = it }, label = { Text("ঠিকানা") }, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(profileMemberNo, { profileMemberNo = it }, label = { Text("সদস্য নম্বর") }, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(profileJoinDate, { profileJoinDate = it }, label = { Text("যোগদানের তারিখ") }, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(profileBio, { profileBio = it }, label = { Text("সংক্ষিপ্ত পরিচিতি") }, modifier = Modifier.fillMaxWidth())
                                Button(onClick = {
                                    if (profileFullName.isBlank()) message = "পূর্ণ নাম লিখুন"
                                    else {
                                        val requestedProfile = mapOf("fullName" to profileFullName.trim(), "phone" to profilePhone.trim(), "address" to profileAddress.trim(), "memberNo" to profileMemberNo.trim(), "joinDate" to profileJoinDate.trim(), "bio" to profileBio.trim())
                                        db.collection("users").document(currentUser!!.uid).update("pendingProfile", requestedProfile)
                                            .addOnSuccessListener { profilePending = true; message = "প্রোফাইল পরিবর্তনের আবেদন Admin-এর অনুমোদনের জন্য পাঠানো হয়েছে" }
                                            .addOnFailureListener { message = "প্রোফাইল আবেদন পাঠানো হয়নি: " + it.localizedMessage }
                                    }
                                }, modifier = Modifier.fillMaxWidth()) { Text("নিজের প্রোফাইল সংরক্ষণ") }
                            }
                            Text("সদস্য প্রোফাইল তালিকা", style = MaterialTheme.typography.titleMedium)
                            memberData.forEach { m ->
                                val p = memberProfiles.firstOrNull { it.member == m }
                                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                    Column(Modifier.padding(12.dp)) {
                                        Text(p?.fullName?.ifBlank { m } ?: m, style = MaterialTheme.typography.titleMedium)
                                        if (!p?.memberNo.isNullOrBlank()) Text("সদস্য নম্বর: ${p?.memberNo}")
                                        if (!p?.phone.isNullOrBlank()) Text("মোবাইল: ${p?.phone}")
                                        if (!p?.address.isNullOrBlank()) Text("ঠিকানা: ${p?.address}")
                                        if (!p?.joinDate.isNullOrBlank()) Text("যোগদানের তারিখ: ${p?.joinDate}")
                                        if (!p?.bio.isNullOrBlank()) Text("পরিচিতি: ${p?.bio}")
                                        if (p == null) Text("প্রোফাইলের তথ্য এখনো যোগ করা হয়নি")
                                    }
                                }
                            }
                        }

                        "documents" -> {
                            Text("সদস্যদের হিসাব ও ডকুমেন্ট", style = MaterialTheme.typography.titleLarge)
                            Text("যেকোনো সদস্যের প্রোফাইলে সাধারণ হিসাবের PDF বা ছবি জমা দিন। সর্বোচ্চ ফাইল ৪৫০ KB।")
                            Box {
                                OutlinedButton(onClick = { targetMenu = true }) { Text("যার প্রোফাইলে জমা হবে: $documentTarget") }
                                DropdownMenu(expanded = targetMenu, onDismissRequest = { targetMenu = false }) {
                                    memberData.forEach { m -> DropdownMenuItem(text = { Text(m) }, onClick = { documentTarget = m; targetMenu = false }) }
                                }
                            }
                            OutlinedTextField(documentUploader, { documentUploader = it }, label = { Text("আপনার নাম (আপলোডকারী)") }, modifier = Modifier.fillMaxWidth())
                            OutlinedButton(onClick = { documentPicker.launch(arrayOf("application/pdf", "image/*")) }, modifier = Modifier.fillMaxWidth()) { Text(if (selectedDocumentBytes == null) "PDF / ছবি নির্বাচন করুন" else "ফাইল: $selectedDocumentName") }
                            Button(onClick = {
                                val bytes = selectedDocumentBytes
                                if (documentTarget.isBlank() || documentUploader.isBlank() || bytes == null) documentMessage = "সদস্য নির্বাচন, আপনার নাম ও ফাইল দিন"
                                else if (documentBusy) documentMessage = "আপলোড চলছে, অপেক্ষা করুন"
                                else {
                                    documentBusy = true
                                    val payload = hashMapOf<String, Any>("targetMember" to documentTarget, "uploader" to documentUploader.trim().take(60), "fileName" to selectedDocumentName.take(100), "mimeType" to selectedDocumentMime.take(100), "fileData" to Base64.encodeToString(bytes, Base64.NO_WRAP), "createdAt" to System.currentTimeMillis(), "status" to "pending")
                                    db.collection("documentSubmissions").add(payload).addOnSuccessListener { documentBusy = false; selectedDocumentBytes = null; selectedDocumentName = ""; documentMessage = "ফাইল অ্যাডমিনের অনুমোদনের জন্য জমা হয়েছে" }.addOnFailureListener { documentBusy = false; documentMessage = "জমা হয়নি: " + it.localizedMessage }
                                }
                            }, enabled = !documentBusy, modifier = Modifier.fillMaxWidth()) { Text(if (documentBusy) "জমা হচ্ছে..." else "অনুমোদনের জন্য জমা দিন") }
                            if (documentMessage.isNotBlank()) Text(documentMessage)
                            if (isAdmin) {
                                Text("Google Drive থেকে ডকুমেন্ট যুক্ত করুন", style = MaterialTheme.typography.titleMedium)
                                Text("প্রথমে Drive-এ ফাইলটি অনুমোদিত ডকুমেন্ট ফোল্ডারে রাখুন এবং ফাইলের Share access ‘Anyone with the link — Viewer’ করুন।")
                                OutlinedTextField(driveDocumentName, { driveDocumentName = it }, label = { Text("ডকুমেন্টের নাম") }, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(driveDocumentUrl, { driveDocumentUrl = it }, label = { Text("Google Drive শেয়ার লিংক") }, modifier = Modifier.fillMaxWidth())
                                Button(onClick = {
                                    val link = driveDocumentUrl.trim()
                                    if (documentTarget.isBlank() || driveDocumentName.isBlank() || !link.startsWith("https://")) {
                                        documentMessage = "সদস্য, ডকুমেন্টের নাম ও সঠিক https লিংক দিন"
                                    } else {
                                        val driveData = hashMapOf<String, Any>(
                                            "targetMember" to documentTarget,
                                            "uploader" to "Admin",
                                            "fileName" to driveDocumentName.trim().take(100),
                                            "mimeType" to "application/octet-stream",
                                            "driveUrl" to link,
                                            "createdAt" to System.currentTimeMillis(),
                                            "status" to "approved"
                                        )
                                        db.collection("memberDocuments").add(driveData)
                                            .addOnSuccessListener {
                                                driveDocumentName = ""
                                                driveDocumentUrl = ""
                                                documentMessage = "Drive ডকুমেন্ট সদস্যের প্রোফাইলে যুক্ত হয়েছে"
                                            }
                                            .addOnFailureListener { documentMessage = "লিংক যুক্ত হয়নি: " + it.localizedMessage }
                                    }
                                }, modifier = Modifier.fillMaxWidth()) { Text("Drive ডকুমেন্ট যুক্ত করুন") }
                                Text("অনুমোদনের অপেক্ষায়", style = MaterialTheme.typography.titleMedium)
                                if (pendingDocuments.isEmpty()) Text("নতুন কোনো ফাইল জমা নেই")
                                pendingDocuments.forEach { item ->
                                    val id = item["id"] as? String ?: ""
                                    val target = item["targetMember"] as? String ?: ""
                                    val uploader = item["uploader"] as? String ?: ""
                                    val fileName = item["fileName"] as? String ?: "ফাইল"
                                    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                        Column(Modifier.padding(10.dp)) {
                                            Text("$target — $fileName", style = MaterialTheme.typography.titleSmall)
                                            Text("জমাদানকারী: $uploader")
                                            Text("ফাইলের ডেটা সংরক্ষিত; অনুমোদনের আগে সাধারণ সদস্যদের কাছে প্রকাশিত নয়।")
                                            OutlinedButton(onClick = {
                                                try {
                                                    val saved = downloadMemberDocument(context, item["fileData"] as? String ?: "", fileName, item["mimeType"] as? String ?: "application/octet-stream")
                                                    Toast.makeText(context, "যাচাইয়ের জন্য ডাউনলোড: " + saved, Toast.LENGTH_LONG).show()
                                                } catch (e: Exception) { Toast.makeText(context, "ডাউনলোড ব্যর্থ: " + e.localizedMessage, Toast.LENGTH_LONG).show() }
                                            }) { Text("ফাইল যাচাইয়ের জন্য ডাউনলোড") }
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Button(onClick = {
                                                    val publicData = item.filterKeys { it != "id" }.toMutableMap()
                                                    publicData["status"] = "approved"
                                                    publicData["approvedAt"] = System.currentTimeMillis()
                                                    db.collection("memberDocuments").document(id).set(publicData).addOnSuccessListener { db.collection("documentSubmissions").document(id).update("status", "approved"); documentMessage = "ফাইল অনুমোদিত হয়েছে" }.addOnFailureListener { documentMessage = "অনুমোদন ব্যর্থ: " + it.localizedMessage }
                                                }) { Text("অনুমোদন") }
                                                OutlinedButton(onClick = { db.collection("documentSubmissions").document(id).update("status", "rejected").addOnSuccessListener { documentMessage = "ফাইল বাতিল করা হয়েছে" }.addOnFailureListener { documentMessage = "আপডেট ব্যর্থ: " + it.localizedMessage } }) { Text("বাতিল") }
                                            }
                                        }
                                    }
                                }
                            }
                            Text("অনুমোদিত ডকুমেন্ট", style = MaterialTheme.typography.titleMedium)
                            memberData.forEach { member ->
                                val docs = approvedDocuments.filter { it["targetMember"] == member }
                                if (docs.isNotEmpty()) {
                                    Text(member, style = MaterialTheme.typography.titleSmall)
                                    docs.forEach { item ->
                                        Text((item["fileName"] as? String ?: "ডকুমেন্ট") + " — জমা দিয়েছেন: " + (item["uploader"] as? String ?: ""))
                                        Text("অনুমোদিত; সদস্যরা দেখতে পারবেন, পরিবর্তন করতে পারবেন না।")
                                        OutlinedButton(onClick = {
                                            try {
                                                val driveUrl = item["driveUrl"] as? String
                                                if (!driveUrl.isNullOrBlank()) {
                                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(driveUrl)))
                                                } else {
                                                    val saved = downloadMemberDocument(context, item["fileData"] as? String ?: "", item["fileName"] as? String ?: "document", item["mimeType"] as? String ?: "application/octet-stream")
                                                    Toast.makeText(context, "ডাউনলোড হয়েছে: " + saved, Toast.LENGTH_LONG).show()
                                                }
                                            } catch (e: Exception) { Toast.makeText(context, "ফাইল খোলা যায়নি: " + e.localizedMessage, Toast.LENGTH_LONG).show() }
                                        }) { Text(if ((item["driveUrl"] as? String).isNullOrBlank()) "ডাউনলোড" else "Drive-এ দেখুন") }
                                        HorizontalDivider()
                                    }
                                }
                            }
                            if (approvedDocuments.isEmpty()) Text("এখনো কোনো অনুমোদিত ফাইল নেই")
                        }
                        "members" -> {
                            Text("সদস্যের ব্যালেন্স", style = MaterialTheme.typography.titleLarge)
                            if (isAdmin && pendingAccountRequests.isNotEmpty()) {
                                Text("নতুন সদস্যের আবেদন", style = MaterialTheme.typography.titleMedium)
                                pendingAccountRequests.forEach { req ->
                                    val d = req.second; val member = d["requestedMember"] as? String ?: ""
                                    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                        Column(Modifier.padding(10.dp)) {
                                            Text(d["email"] as? String ?: "Gmail অজানা")
                                            Text("সদস্য: " + member)
                                            Button(onClick = {
                                                if (member !in memberData) message = "নির্বাচিত সদস্য তালিকায় নেই"
                                                else db.collection("users").document(req.first).update(mapOf("active" to true, "memberName" to member, "approvedAt" to System.currentTimeMillis()))
                                                    .addOnSuccessListener { message = member + "-এর অ্যাকাউন্ট অনুমোদিত হয়েছে" }
                                                    .addOnFailureListener { message = "অনুমোদন ব্যর্থ: " + it.localizedMessage }
                                            }, modifier = Modifier.fillMaxWidth()) { Text("সদস্যকে অনুমোদন দিন") }
                                        }
                                    }
                                }
                            }
                            Text("বছর: $reportYear")
                            OutlinedTextField(reportYear, { reportYear = it },
                                label = { Text("রিপোর্টের বছর (যেমন 2026)") })
                            memberData.toList().forEach { m ->
                                val paid = deposits.filter {
                                    it.member == m && it.period.startsWith(reportYear)
                                }.sumOf { it.amount }
                                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                    Column(Modifier.padding(12.dp)) {
                                        Text(m, style = MaterialTheme.typography.titleMedium)
                                        Text("এই বছরে জমা: ${money(paid)}")
                                        Text("বার্ষিক চাঁদা: ${money(60000.0)}")
                                        Text("বকেয়া: ${money((60000.0 - paid).coerceAtLeast(0.0))}")
                                        val chargedFine = fineCharges.filter { it.member == m && it.date.startsWith(reportYear) }.sumOf { it.amount }
                                        val paidFine = finePayments.filter { it.member == m && it.date.startsWith(reportYear) }.sumOf { it.amount }
                                        Text("জরিমানা ধার্য: ${money(chargedFine)} | আদায়: ${money(paidFine)} | বাকি: ${money((chargedFine - paidFine).coerceAtLeast(0.0))}")
                                    }
                                }
                            }
                        }

                        "expense" -> {
                            Text("খরচের হিসাব", style = MaterialTheme.typography.titleLarge)
if (isAdmin) {
                            OutlinedTextField(expenseTitle, { expenseTitle = it },
                                label = { Text("খরচের বিবরণ") }, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(expenseDate, { expenseDate = it },
                                label = { Text("তারিখ (yyyy-MM-dd)") }, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(expenseAmount, { expenseAmount = it },
                                label = { Text("টাকার পরিমাণ") }, modifier = Modifier.fillMaxWidth())
                            Button(onClick = {
                                val amount = expenseAmount.toDoubleOrNull()
                                if (expenseTitle.isNotBlank() && amount != null && amount > 0 &&
                                    expenseDate.length == 10) {
                                    val record = Expense(expenseTitle.trim(), expenseDate, amount)
                                    if (editingExpenseIndex >= 0 && editingExpenseIndex < expenses.size) expenses[editingExpenseIndex] = record else expenses.add(record)
                                    editingExpenseIndex = -1; saveExpenses(); expenseTitle = ""; expenseAmount = ""; message = "খরচের হিসাব সংরক্ষণ হয়েছে"
                                } else message = "সঠিক বিবরণ, তারিখ ও পরিমাণ দিন"
                            }, modifier = Modifier.fillMaxWidth()) { Text("খরচ সংরক্ষণ") }
                            Text(message)
}
                            expenses.toList().asReversed().forEach { e ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("${e.date} | ${e.title} | ${money(e.amount)}", modifier = Modifier.weight(1f))
                                    if (isAdmin) {
                                        TextButton(onClick = { editingExpenseIndex = expenses.indexOf(e); expenseTitle = e.title; expenseDate = e.date; expenseAmount = e.amount.toString() }) { Text("সম্পাদনা") }
                                        TextButton(onClick = { expenses.remove(e); editingExpenseIndex = -1; saveExpenses(); message = "খরচের হিসাব মুছে ফেলা হয়েছে" }) { Text("মুছুন", color = MaterialTheme.colorScheme.error) }
                                    }
                                }
                                HorizontalDivider()
                            }
                        }

                        "investment" -> {
                            Text("বিনিয়োগের হিসাব", style = MaterialTheme.typography.titleLarge)
if (isAdmin) {
                            OutlinedTextField(investTitle, { investTitle = it },
                                label = { Text("বিনিয়োগের বিবরণ") }, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(investDate, { investDate = it },
                                label = { Text("তারিখ (yyyy-MM-dd)") }, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(investAmount, { investAmount = it },
                                label = { Text("বিনিয়োগের পরিমাণ") }, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(returnedAmount, { returnedAmount = it },
                                label = { Text("ফেরত/বিক্রির মোট টাকা") }, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(investDocumentUrl, { investDocumentUrl = it }, label = { Text("ডকুমেন্টের Google Drive লিংক (ঐচ্ছিক)") }, modifier = Modifier.fillMaxWidth())
                            Button(onClick = {
                                val amount = investAmount.toDoubleOrNull()
                                val returned = returnedAmount.toDoubleOrNull() ?: 0.0
                                if (investTitle.isNotBlank() && amount != null && amount > 0 &&
                                    returned >= 0 && investDate.length == 10) {
                                    val record = Investment(investTitle.trim(), investDate, amount, returned, investDocumentUrl.trim())
                                    if (editingInvestmentIndex >= 0 && editingInvestmentIndex < investments.size) investments[editingInvestmentIndex] = record else investments.add(record)
                                    editingInvestmentIndex = -1; saveInvestments(); investTitle = ""; investAmount = ""; returnedAmount = ""; investDocumentUrl = ""; message = "বিনিয়োগের হিসাব সংরক্ষণ হয়েছে"
                                } else message = "সঠিক বিবরণ, তারিখ ও পরিমাণ দিন"
                            }, modifier = Modifier.fillMaxWidth()) { Text("বিনিয়োগ সংরক্ষণ") }
                            Text(message)
}
                            investments.toList().asReversed().forEach { inv ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("${inv.date} | ${inv.title}", modifier = Modifier.weight(1f))
                                    if (isAdmin) {
                                        TextButton(onClick = { editingInvestmentIndex = investments.indexOf(inv); investTitle = inv.title; investDate = inv.date; investAmount = inv.amount.toString(); returnedAmount = inv.returned.toString(); investDocumentUrl = inv.documentUrl }) { Text("সম্পাদনা") }
                                        TextButton(onClick = { investments.remove(inv); editingInvestmentIndex = -1; saveInvestments(); message = "বিনিয়োগের হিসাব মুছে ফেলা হয়েছে" }) { Text("মুছুন", color = MaterialTheme.colorScheme.error) }
                                    }
                                }
                                Text("বিনিয়োগ: ${money(inv.amount)} | ফেরত: ${money(inv.returned)}")
                                Text("লাভ/ক্ষতি: ${money(inv.returned - inv.amount)}")
                                if (inv.documentUrl.isNotBlank()) TextButton(onClick = { try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(inv.documentUrl))) } catch (_: Exception) { message = "ডকুমেন্ট খোলা যাচ্ছে না" } }) { Text("বিনিয়োগের ডকুমেন্ট দেখুন") }
                                HorizontalDivider()
                            }
                        }

                        "report" -> {
                            Text("বার্ষিক রিপোর্ট", style = MaterialTheme.typography.titleLarge)
                            OutlinedTextField(reportYear, { reportYear = it },
                                label = { Text("বছর (যেমন 2026)") })
                            val yearDeposits = deposits.filter { it.period.startsWith(reportYear) }.sumOf { it.amount + it.fine }
                            val yearExpenses = expenses.filter { it.date.startsWith(reportYear) }.sumOf { it.amount }
                            val yearInvestments = investments.filter { it.date.startsWith(reportYear) }.sumOf { it.amount }
                            val yearReturns = investments.filter { it.date.startsWith(reportYear) }.sumOf { it.returned }
                            val yearProfit = yearReturns - yearInvestments
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(16.dp)) {
                                    Text("$reportYear সালের হিসাব")
                                    Text("মোট চাঁদা: ${money(yearDeposits)}")
                                    val yearFineCharged = fineCharges.filter { it.date.startsWith(reportYear) }.sumOf { it.amount }
                                    val yearFinePaid = finePayments.filter { it.date.startsWith(reportYear) }.sumOf { it.amount }
                                    Text("জরিমানা ধার্য: ${money(yearFineCharged)}")
                                    Text("জরিমানা আদায়: ${money(yearFinePaid)}")
                                    Text("জরিমানা বাকি (মোট): ${money((yearFineCharged - yearFinePaid).coerceAtLeast(0.0))}")
                                    Text("মোট খরচ: ${money(yearExpenses)}")
                                    Text("বিনিয়োগ: ${money(yearInvestments)}")
                                    Text("বিনিয়োগ থেকে ফেরত: ${money(yearReturns)}")
                                    Text("বিনিয়োগের লাভ/ক্ষতি: ${money(yearProfit)}")
                                    Text("বছরের নগদ উদ্বৃত্ত: ${money(yearDeposits + yearFinePaid - yearExpenses - yearInvestments + yearReturns)}")
                                    Text("১০ জনের বার্ষিক চাঁদার লক্ষ্য: ${money(memberData.size * 60000.0)}")
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Button(onClick = {
                                try {
                                    val name = exportAnnualPdf(context, reportYear, memberData.toList(), deposits.toList(), expenses.toList(), investments.toList())
                                    Toast.makeText(context, "PDF ডাউনলোড হয়েছে: $name", Toast.LENGTH_LONG).show()
                                } catch (e: Exception) {
                                    Toast.makeText(context, "PDF তৈরি হয়নি: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                                }
                            }, modifier = Modifier.fillMaxWidth()) { Text("বার্ষিক হিসাব PDF ডাউনলোড") }
                            Spacer(Modifier.height(8.dp))
                            Text("মাসভিত্তিক চাঁদা")
                            (1..12).forEach { month ->
                                val monthText = "%02d".format(month)
                                val sum = deposits.filter {
                                    it.period == "$reportYear-$monthText"
                                }.sumOf { it.amount + it.fine }
                                Text("$monthText মাস: ${money(sum)}")
                            }
                        }
                    }
                }
                }
            }
        }
    }
}
