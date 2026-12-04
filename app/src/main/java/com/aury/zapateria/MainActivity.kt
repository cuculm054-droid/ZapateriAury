package com.aury.zapateria

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aury.zapateria.data.AppDatabase
import com.aury.zapateria.data.Product
import com.aury.zapateria.data.ProductDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*

// Colores estilo Treinta
val BrandYellow = Color(0xFFFFC107)
val BrandDark = Color(0xFF1E2229)
val GreenIncome = Color(0xFF1B9E5A)
val RedExpense = Color(0xFFD9383A)
val BgGray = Color(0xFFF5F6F8)

data class Movement(
    val id: Long = System.currentTimeMillis(),
    val isIncome: Boolean,
    val concept: String,
    val amount: Double,
    val method: String = "Efectivo",
    val timestamp: Long = System.currentTimeMillis()
)

data class DebtItem(
    val id: Long = System.currentTimeMillis(),
    val clientName: String,
    val phone: String,
    val detail: String,
    val total: Double,
    val paid: Double,
    val timestamp: Long = System.currentTimeMillis()
) {
    val pending: Double get() = (total - paid).coerceAtLeast(0.0)
}

class AuryViewModel(private val dao: ProductDao, context: Context) : ViewModel() {
    private val prefs = context.getSharedPreferences("aury_finance_prefs", Context.MODE_PRIVATE)

    val products = dao.all().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    var movements by mutableStateOf(loadMovements())
        private set

    var debts by mutableStateOf(loadDebts())
        private set

    fun addProduct(p: Product) = viewModelScope.launch { dao.insert(p) }
    fun updateProduct(p: Product) = viewModelScope.launch { dao.update(p) }
    fun deleteProduct(p: Product) = viewModelScope.launch { dao.delete(p) }

    fun addMovement(m: Movement) {
        movements = listOf(m) + movements
        saveMovements()
    }

    fun deleteMovement(id: Long) {
        movements = movements.filterNot { it.id == id }
        saveMovements()
    }

    fun registerSaleFromCart(cart: Map<Product, Int>, method: String, extraNote: String) {
        if (cart.isEmpty()) return
        var total = 0.0
        val parts = mutableListOf<String>()
        viewModelScope.launch {
            cart.forEach { (prod, qty) ->
                total += prod.sellPrice * qty
                parts.add("${qty}x ${prod.name}")
                val newStock = (prod.stock - qty).coerceAtLeast(0)
                dao.update(prod.copy(stock = newStock))
            }
            val desc = parts.joinToString(", ") + if (extraNote.isNotBlank()) " ($extraNote)" else ""
            addMovement(Movement(isIncome = true, concept = desc, amount = total, method = method))
        }
    }

    fun addDebt(d: DebtItem) {
        debts = listOf(d) + debts
        saveDebts()
        if (d.paid > 0) {
            addMovement(Movement(isIncome = true, concept = "Abono inicial: ${d.clientName}", amount = d.paid))
        }
    }

    fun addPaymentToDebt(debtId: Long, payment: Double) {
        if (payment <= 0) return
        var client = ""
        debts = debts.map {
            if (it.id == debtId) {
                client = it.clientName
                it.copy(paid = (it.paid + payment).coerceAtMost(it.total))
            } else it
        }
        saveDebts()
        if (client.isNotEmpty()) {
            addMovement(Movement(isIncome = true, concept = "Abono deuda: $client", amount = payment))
        }
    }

    fun deleteDebt(debtId: Long) {
        debts = debts.filterNot { it.id == debtId }
        saveDebts()
    }

    private fun saveMovements() {
        val arr = JSONArray()
        movements.forEach { m ->
            arr.put(JSONObject().apply {
                put("id", m.id)
                put("isIncome", m.isIncome)
                put("concept", m.concept)
                put("amount", m.amount)
                put("method", m.method)
                put("timestamp", m.timestamp)
            })
        }
        prefs.edit().putString("movements", arr.toString()).apply()
    }

    private fun loadMovements(): List<Movement> {
        val raw = prefs.getString("movements", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Movement(
                    id = o.getLong("id"),
                    isIncome = o.getBoolean("isIncome"),
                    concept = o.getString("concept"),
                    amount = o.getDouble("amount"),
                    method = o.optString("method", "Efectivo"),
                    timestamp = o.getLong("timestamp")
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveDebts() {
        val arr = JSONArray()
        debts.forEach { d ->
            arr.put(JSONObject().apply {
                put("id", d.id)
                put("clientName", d.clientName)
                put("phone", d.phone)
                put("detail", d.detail)
                put("total", d.total)
                put("paid", d.paid)
                put("timestamp", d.timestamp)
            })
        }
        prefs.edit().putString("debts", arr.toString()).apply()
    }

    private fun loadDebts(): List<DebtItem> {
        val raw = prefs.getString("debts", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                DebtItem(
                    id = o.getLong("id"),
                    clientName = o.getString("clientName"),
                    phone = o.optString("phone", ""),
                    detail = o.optString("detail", ""),
                    total = o.getDouble("total"),
                    paid = o.getDouble("paid"),
                    timestamp = o.getLong("timestamp")
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}

class AuryFactory(private val dao: ProductDao, private val context: Context) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(c: Class<T>): T = AuryViewModel(dao, context) as T
}

class MainActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val dao = AppDatabase.get(this).productDao()
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = BrandDark,
                    secondary = BrandYellow,
                    background = BgGray,
                    surface = Color.White
                )
            ) {
                AuryApp(dao)
            }
        }
    }
}

fun formatQ(amount: Double): String = "Q ${"%,.2f".format(Locale.US, amount)}"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuryApp(dao: ProductDao) {
    val context = LocalContext.current
    val vm: AuryViewModel = viewModel(factory = AuryFactory(dao, context))
    val products by vm.products.collectAsState()

    var currentTab by remember { mutableIntStateOf(1) } // 0: Inicio, 1: Balance, 2: Deudas, 3: Inventario
    var showNewSale by remember { mutableStateOf(false) }
    var showNewExpense by remember { mutableStateOf(false) }
    var showAddProduct by remember { mutableStateOf(false) }
    var editingProduct by remember { mutableStateOf<Product?>(null) }
    var showAddDebt by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = BrandYellow,
                    titleContentColor = BrandDark
                ),
                title = {
                    Column {
                        Text("Zapatería AURY", fontWeight = FontWeight.Bold, fontSize = 19.sp)
