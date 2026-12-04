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

    fun registerSaleFromCart(cart: Map<Product, Int>, method: String) {
        if (cart.isEmpty()) return
        var total = 0.0
        val parts = mutableListOf<String>()
        viewModelScope.launch {
            cart.forEach { (prod, qty) ->
                total += prod.sellPrice * qty
                parts.add("${qty}x ${prod.name}")
                dao.update(prod.copy(stock = (prod.stock - qty).coerceAtLeast(0)))
            }
            addMovement(Movement(isIncome = true, concept = parts.joinToString(", "), amount = total, method = method))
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
                put("id", m.id); put("isIncome", m.isIncome); put("concept", m.concept)
                put("amount", m.amount); put("method", m.method); put("timestamp", m.timestamp)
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
                Movement(o.getLong("id"), o.getBoolean("isIncome"), o.getString("concept"),
                    o.getDouble("amount"), o.optString("method", "Efectivo"), o.getLong("timestamp"))
            }
        } catch (_: Exception) { emptyList() }
    }

    private fun saveDebts() {
        val arr = JSONArray()
        debts.forEach { d ->
            arr.put(JSONObject().apply {
                put("id", d.id); put("clientName", d.clientName); put("phone", d.phone)
                put("detail", d.detail); put("total", d.total); put("paid", d.paid); put("timestamp", d.timestamp)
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
                DebtItem(o.getLong("id"), o.getString("clientName"), o.optString("phone", ""),
                    o.optString("detail", ""), o.getDouble("total"), o.getDouble("paid"), o.getLong("timestamp"))
            }
        } catch (_: Exception) { emptyList() }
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
            MaterialTheme(colorScheme = lightColorScheme(primary = BrandDark, secondary = BrandYellow, background = BgGray, surface = Color.White)) {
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

    var currentTab by remember { mutableIntStateOf(1) }
    var showNewSale by remember { mutableStateOf(false) }
    var showNewExpense by remember { mutableStateOf(false) }
    var showAddProduct by remember { mutableStateOf(false) }
    var editingProduct by remember { mutableStateOf<Product?>(null) }
    var showAddDebt by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = BrandYellow, titleContentColor = BrandDark),
                title = {
                    Column {
                        Text("Zapatería AURY", fontWeight = FontWeight.Bold, fontSize = 19.sp)
                        Text("Propietario • Control de Negocio", fontSize = 12.sp, color = BrandDark.copy(alpha = 0.75f))
                    }
                },
                actions = {
                    Surface(shape = RoundedCornerShape(16.dp), color = BrandDark.copy(alpha = 0.1f), modifier = Modifier.padding(end = 12.dp)) {
                        Text("${products.sumOf { it.stock }} pares", modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = BrandDark)
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = BrandDark) {
                listOf(
                    Triple("Inicio", Icons.Default.Home, 0),
                    Triple("Balance", Icons.Default.ShoppingCart, 1),
                    Triple("Deudas", Icons.Default.Person, 2),
                    Triple("Inventario", Icons.Default.List, 3)
                ).forEach { (label, icon, index) ->
                    NavigationBarItem(
                        selected = currentTab == index,
                        onClick = { currentTab = index },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label, fontSize = 11.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = BrandDark, selectedTextColor = BrandYellow, indicatorColor = BrandYellow,
                            unselectedIconColor = Color.White.copy(alpha = 0.7f), unselectedTextColor = Color.White.copy(alpha = 0.7f)
                        )
                    )
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().background(BgGray)) {
            when (currentTab) {
                0 -> HomeScreen(products, vm.movements, vm.debts, { currentTab = 2 }, { currentTab = 3 }, { showNewSale = true }, { showNewExpense = true }, { showAddProduct = true })
                1 -> BalanceScreen(vm.movements, { showNewSale = true }, { showNewExpense = true }, { vm.deleteMovement(it) })
                2 -> DebtsScreen(vm.debts, { showAddDebt = true }, { id, amt -> vm.addPaymentToDebt(id, amt) }, { vm.deleteDebt(it) })
                3 -> InventoryScreen(products, { showAddProduct = true }, { editingProduct = it }, { vm.deleteProduct(it) })
            }
        }
    }

    if (showNewSale) NewSaleDialog(products, { showNewSale = false }, { c, m -> vm.registerSaleFromCart(c, m); showNewSale = false }, { con, a, m -> vm.addMovement(Movement(isIncome = true, concept = con, amount = a, method = m)); showNewSale = false })
    if (showNewExpense) NewExpenseDialog({ showNewExpense = false }, { con, a, m -> vm.addMovement(Movement(isIncome = false, concept = con, amount = a, method = m)); showNewExpense = false })
    if (showAddProduct) ProductFormDialog(null, { showAddProduct = false }, { vm.addProduct(it); showAddProduct = false })
    editingProduct?.let { prod -> ProductFormDialog(prod, { editingProduct = null }, { vm.updateProduct(it); editingProduct = null }) }
    if (showAddDebt) AddDebtDialog({ showAddDebt = false }, { vm.addDebt(it); showAddDebt = false })
}

@Composable
fun HomeScreen(products: List<Product>, movements: List<Movement>, debts: List<DebtItem>, onGoDebts: () -> Unit, onGoInventory: () -> Unit, onNewSale: () -> Unit, onNewExpense: () -> Unit, onNewProduct: () -> Unit) {
    val totalIncome = movements.filter { it.isIncome }.sumOf { it.amount }
    val totalExpense = movements.filter { !it.isIncome }.sumOf { it.amount }
    val pendingDebts = debts.sumOf { it.pending }
    val inventoryValue = products.sumOf { it.sellPrice * it.stock }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color.White), elevation = CardDefaults.cardElevation(2.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text("Resumen General", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = BrandDark)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        Text("Utilidad neta", fontSize = 12.sp, color = Color.Gray)
                        Text(formatQ(totalIncome - totalExpense), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = BrandDark)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Por cobrar (Fiados)", fontSize = 12.sp, color = Color.Gray)
                        Text(formatQ(pendingDebts), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = RedExpense)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Valor en inventario:", fontSize = 13.sp, color = Color.Gray)
                    Text(formatQ(inventoryValue), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = GreenIncome)
                }
            }
        }
        Text("Gestiona tu zapatería", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = BrandDark)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QuickActionCard("Nueva Venta", "Registrar ingreso", Icons.Default.AddCircle, GreenIncome, Modifier.weight(1f), onNewSale)
            QuickActionCard("Nuevo Gasto", "Pagos y compras", Icons.Default.ShoppingCart, RedExpense, Modifier.weight(1f), onNewExpense)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QuickActionCard("Agregar Zapato", "${products.size} modelos", Icons.Default.Add, BrandDark, Modifier.weight(1f), onNewProduct)
            QuickActionCard("Ver Deudas", "${debts.count { it.pending > 0 }} clientes", Icons.Default.Person, Color(0xFFE67E22), Modifier.weight(1f), onGoDebts)
        }
        val lowStock = products.filter { it.stock <= 2 }
        if (lowStock.isNotEmpty()) {
            Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF8E1))) {
                Column(Modifier.padding(14.dp)) {
                    Text("Pocas existencias (${lowStock.size})", fontWeight = FontWeight.Bold, color = BrandDark)
                    lowStock.take(4).forEach { Text("• ${it.name} (Talla ${it.size}) — Quedan ${it.stock}", fontSize = 13.sp) }
                    TextButton(onClick = onGoInventory) { Text("Ir al inventario →", fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}

@Composable
fun QuickActionCard(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Card(modifier = modifier.clickable { onClick() }, shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color.White), elevation = CardDefaults.cardElevation(2.dp)) {
        Column(Modifier.padding(14.dp)) {
            Box(Modifier.size(38.dp).clip(CircleShape).background(tint.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) { Icon(icon, contentDescription = title, tint = tint) }
            Spacer(Modifier.height(10.dp))
            Text(title, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = BrandDark)
            Text(subtitle, fontSize = 12.sp, color = Color.Gray)
        }
    }
}

@Composable
fun BalanceScreen(movements: List<Movement>, onNewSale: () -> Unit, onNewExpense: () -> Unit, onDeleteMovement: (Long) -> Unit) {
    var period by remember { mutableIntStateOf(0) }
    var search by remember { mutableStateOf("") }
    val filtered = remember(movements, period, search) {
        val now = Calendar.getInstance()
        movements.filter { m ->
            val matchText = search.isBlank() || m.concept.contains(search, ignoreCase = true)
            val cal = Calendar.getInstance().apply { timeInMillis = m.timestamp }
            val matchTime = when (period) {
                0 -> cal.get(Calendar.YEAR) == now.get(Calendar.YEAR) && cal.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)
                1 -> (now.timeInMillis - m.timestamp) <= 7L * 24 * 60 * 60 * 1000
                2 -> cal.get(Calendar.YEAR) == now.get(Calendar.YEAR) && cal.get(Calendar.MONTH) == now.get(Calendar.MONTH)
                else -> true
            }
            matchText && matchTime
        }
    }
    val totalSales = filtered.filter { it.isIncome }.sumOf { it.amount }
    val totalExpenses = filtered.filter { !it.isIncome }.sumOf { it.amount }
    val utility = totalSales - totalExpenses

