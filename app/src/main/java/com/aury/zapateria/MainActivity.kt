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

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().background(BrandYellow).padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Diario", "Semanal", "Mensual", "Todo").forEachIndexed { idx, label ->
                val selected = period == idx
                Surface(modifier = Modifier.weight(1f).clickable { period = idx }, shape = RoundedCornerShape(8.dp), color = if (selected) BrandDark else Color.White.copy(alpha = 0.6f)) {
                    Box(Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (selected) Color.White else BrandDark)
                    }
                }
            }
        }
        LazyColumn(Modifier.weight(1f).padding(horizontal = 14.dp), contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color.White), elevation = CardDefaults.cardElevation(2.dp)) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Utilidad total", fontSize = 13.sp, color = Color.Gray)
                            Text(formatQ(utility), fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = if (utility >= 0) BrandDark else RedExpense)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Ventas totales", fontSize = 11.sp, color = Color.Gray)
                            Text(formatQ(totalSales), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = GreenIncome)
                            Spacer(Modifier.height(6.dp))
                            Text("Gastos totales", fontSize = 11.sp, color = Color.Gray)
                            Text(formatQ(totalExpenses), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = RedExpense)
                        }
                    }
                }
            }
            item {
                OutlinedTextField(value = search, onValueChange = { search = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Buscar concepto...") }, leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) }, singleLine = true, shape = RoundedCornerShape(12.dp), colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = Color.White, unfocusedContainerColor = Color.White))
            }
            if (filtered.isEmpty()) {
                item { Box(Modifier.fillMaxWidth().padding(vertical = 36.dp), contentAlignment = Alignment.Center) { Text("No hay movimientos en este período", color = Color.Gray) } }
            } else {
                items(filtered, key = { it.id }) { mov -> MovementRow(mov) { onDeleteMovement(mov.id) } }
            }
        }
        Row(Modifier.fillMaxWidth().background(Color.White).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onNewSale, modifier = Modifier.weight(1f).height(48.dp), colors = ButtonDefaults.buttonColors(containerColor = GreenIncome), shape = RoundedCornerShape(10.dp)) { Text("NUEVA VENTA", fontWeight = FontWeight.Bold, fontSize = 13.sp) }
            Button(onClick = onNewExpense, modifier = Modifier.weight(1f).height(48.dp), colors = ButtonDefaults.buttonColors(containerColor = RedExpense), shape = RoundedCornerShape(10.dp)) { Text("NUEVO GASTO", fontWeight = FontWeight.Bold, fontSize = 13.sp) }
        }
    }
}

@Composable
fun MovementRow(mov: Movement, onDelete: () -> Unit) {
    val fmt = remember { SimpleDateFormat("dd MMM • hh:mm a", Locale("es", "GT")) }
    Card(shape = RoundedCornerShape(12.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(mov.concept, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${fmt.format(Date(mov.timestamp))} • ${mov.method}", fontSize = 11.sp, color = Color.Gray)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text((if (mov.isIncome) "+ " else "- ") + formatQ(mov.amount), fontWeight = FontWeight.Bold, fontSize = 14.sp, color = if (mov.isIncome) GreenIncome else RedExpense)
                Text("Borrar", fontSize = 11.sp, color = Color.Gray, modifier = Modifier.padding(top = 4.dp).clickable { onDelete() })
            }
        }
    }
}
@Composable
fun DebtsScreen(debts: List<DebtItem>, onAddDebt: () -> Unit, onPayDebt: (Long, Double) -> Unit, onDeleteDebt: (Long) -> Unit) {
    var payDialogDebt by remember { mutableStateOf<DebtItem?>(null) }
    Scaffold(containerColor = BgGray, floatingActionButton = {
        ExtendedFloatingActionButton(onClick = onAddDebt, containerColor = BrandYellow, contentColor = BrandDark) {
            Icon(Icons.Default.Add, contentDescription = null); Spacer(Modifier.width(6.dp)); Text("Nuevo fiado", fontWeight = FontWeight.Bold)
        }
    }) { pad ->
        Column(Modifier.padding(pad).padding(14.dp).fillMaxSize()) {
            Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column { Text("Total por cobrar", fontSize = 13.sp, color = Color.Gray); Text(formatQ(debts.sumOf { it.pending }), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = RedExpense) }
                    Text("${debts.count { it.pending > 0 }} activos", fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(12.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 80.dp)) {
                items(debts, key = { it.id }) { debt ->
                    Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                        Column(Modifier.padding(14.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(debt.clientName, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                Text(if (debt.pending <= 0.0) "PAGADO" else "Debe: ${formatQ(debt.pending)}", fontWeight = FontWeight.Bold, color = if (debt.pending <= 0.0) GreenIncome else RedExpense)
                            }
                            if (debt.detail.isNotBlank()) Text(debt.detail, fontSize = 13.sp)
                            Text("Total: ${formatQ(debt.total)} • Abonado: ${formatQ(debt.paid)}", fontSize = 12.sp, color = Color.Gray)
                            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = { onDeleteDebt(debt.id) }) { Text("Eliminar", color = Color.Gray) }
                                if (debt.pending > 0) Button(onClick = { payDialogDebt = debt }, colors = ButtonDefaults.buttonColors(containerColor = GreenIncome)) { Text("Abonar") }
                            }
                        }
                    }
                }
            }
        }
    }
    payDialogDebt?.let { debt ->
        var amountStr by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { payDialogDebt = null }, title = { Text("Abono de ${debt.clientName}") },
            text = { OutlinedTextField(value = amountStr, onValueChange = { amountStr = it }, label = { Text("Monto a abonar (Q)") }, singleLine = true) },
            confirmButton = { Button(onClick = { val a = amountStr.toDoubleOrNull() ?: 0.0; if (a > 0) onPayDebt(debt.id, a); payDialogDebt = null }) { Text("Guardar") } },
            dismissButton = { TextButton(onClick = { payDialogDebt = null }) { Text("Cancelar") } })
    }
}

@Composable
fun InventoryScreen(products: List<Product>, onAddProduct: () -> Unit, onEditProduct: (Product) -> Unit, onDeleteProduct: (Product) -> Unit) {
    var search by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("Todos") }
    val categories = remember(products) { listOf("Todos") + products.map { it.category }.filter { it.isNotBlank() }.distinct() }
    val filtered = remember(products, search, selectedCategory) {
        products.filter { p -> (selectedCategory == "Todos" || p.category.equals(selectedCategory, true)) && (search.isBlank() || p.name.contains(search, true) || p.size.contains(search, true) || p.color.contains(search, true)) }
    }
    Scaffold(containerColor = BgGray, floatingActionButton = {
        ExtendedFloatingActionButton(onClick = onAddProduct, containerColor = BrandYellow, contentColor = BrandDark) {
            Icon(Icons.Default.Add, contentDescription = null); Spacer(Modifier.width(6.dp)); Text("Nuevo zapato", fontWeight = FontWeight.Bold)
        }
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Column(Modifier.fillMaxWidth().background(Color.White).padding(12.dp)) {
                OutlinedTextField(value = search, onValueChange = { search = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Buscar modelo, talla o color...") }, leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) }, singleLine = true, shape = RoundedCornerShape(12.dp))
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    categories.forEach { cat -> FilterChip(selected = selectedCategory == cat, onClick = { selectedCategory = cat }, label = { Text(cat) }) }
                }
            }
            LazyVerticalGrid(columns = GridCells.Fixed(2), contentPadding = PaddingValues(12.dp, 12.dp, 12.dp, 84.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(filtered, key = { it.id }) { prod -> ProductGridCard(prod, { onEditProduct(prod) }, { onDeleteProduct(prod) }) }
            }
        }
    }
}

@Composable
fun ProductGridCard(product: Product, onEdit: () -> Unit, onDelete: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().clickable { onEdit() }, shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color.White), elevation = CardDefaults.cardElevation(2.dp)) {
        Column {
            Box(Modifier.fillMaxWidth().height(115.dp).background(Color(0xFFECEFF1)), contentAlignment = Alignment.Center) {
                ShoeImage(product.photoUri, Modifier.fillMaxSize())
                Surface(modifier = Modifier.align(Alignment.TopEnd).padding(6.dp), shape = RoundedCornerShape(8.dp), color = if (product.stock > 0) BrandDark.copy(alpha = 0.85f) else RedExpense) {
                    Text(if (product.stock > 0) "${product.stock} disp." else "Agotado", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
            Column(Modifier.padding(10.dp)) {
                Text(formatQ(product.sellPrice), fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = BrandDark)
                Text(product.name, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Talla ${product.size} • ${product.color}", fontSize = 11.sp, color = Color.Gray, maxLines = 1)
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Editar", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = GreenIncome, modifier = Modifier.clickable { onEdit() })
                    Text("Borrar", fontSize = 11.sp, color = RedExpense, modifier = Modifier.clickable { onDelete() })
                }
            }
        }
    }
}

@Composable
fun ShoeImage(photoUri: String?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var bitmap by remember(photoUri) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(photoUri) {
        bitmap = if (!photoUri.isNullOrBlank()) withContext(Dispatchers.IO) {
            try { context.contentResolver.openInputStream(Uri.parse(photoUri))?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 2 }) } } catch (_: Exception) { null }
        } else null
    }
    if (bitmap != null) Image(bitmap = bitmap!!.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
    else Text("Sin foto", fontSize = 11.sp, color = Color.Gray)
}
@Composable
fun ProductFormDialog(initial: Product?, onClose: () -> Unit, onSave: (Product) -> Unit) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var category by remember { mutableStateOf(initial?.category ?: "Damas") }
    var size by remember { mutableStateOf(initial?.size ?: "") }
    var color by remember { mutableStateOf(initial?.color ?: "Negro") }
    var buy by remember { mutableStateOf(initial?.buyPrice?.toString() ?: "") }
    var sell by remember { mutableStateOf(initial?.sellPrice?.toString() ?: "") }
    var stock by remember { mutableStateOf(initial?.stock?.toString() ?: "") }
    var photoUri by remember { mutableStateOf(initial?.photoUri) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}; photoUri = uri.toString() }
    }
    AlertDialog(onDismissRequest = onClose, title = { Text(if (initial == null) "Nuevo zapato" else "Editar zapato", fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.fillMaxWidth().height(100.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFFECEFF1)).clickable { picker.launch(arrayOf("image/*")) }, contentAlignment = Alignment.Center) {
                    if (!photoUri.isNullOrBlank()) ShoeImage(photoUri, Modifier.fillMaxSize()) else Text("+ Toca para elegir foto", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Modelo / Nombre") }, singleLine = true)
                OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("Categoría") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = size, onValueChange = { size = it }, label = { Text("Talla") }, modifier = Modifier.weight(1f), singleLine = true)
                    OutlinedTextField(value = color, onValueChange = { color = it }, label = { Text("Color") }, modifier = Modifier.weight(1f), singleLine = true)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = buy, onValueChange = { buy = it }, label = { Text("Costo Q") }, modifier = Modifier.weight(1f), singleLine = true)
                    OutlinedTextField(value = sell, onValueChange = { sell = it }, label = { Text("Venta Q") }, modifier = Modifier.weight(1f), singleLine = true)
                }
                OutlinedTextField(value = stock, onValueChange = { stock = it }, label = { Text("Existencia (pares)") }, singleLine = true)
            }
        },
        confirmButton = { Button(enabled = name.isNotBlank(), colors = ButtonDefaults.buttonColors(containerColor = GreenIncome), onClick = { onSave(Product(initial?.id ?: 0, name.trim(), category.trim().ifBlank { "General" }, size.trim(), color.trim(), buy.toDoubleOrNull() ?: 0.0, sell.toDoubleOrNull() ?: 0.0, stock.toIntOrNull() ?: 0, photoUri)) }) { Text("Guardar") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancelar") } })
}

@Composable
fun NewSaleDialog(products: List<Product>, onClose: () -> Unit, onSaveCart: (Map<Product, Int>, String) -> Unit, onSaveManual: (String, Double, String) -> Unit) {
    var mode by remember { mutableIntStateOf(0) }
    var cart by remember { mutableStateOf<Map<Product, Int>>(emptyMap()) }
    var manualConcept by remember { mutableStateOf("") }
    var manualAmount by remember { mutableStateOf("") }
    var method by remember { mutableStateOf("Efectivo") }
    AlertDialog(onDismissRequest = onClose, title = { Text("Nueva Venta", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = mode == 0, onClick = { mode = 0 }, label = { Text("Del inventario") })
                    FilterChip(selected = mode == 1, onClick = { mode = 1 }, label = { Text("Monto libre") })
                }
                if (mode == 0) {
                    Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        products.forEach { prod ->
                            val qty = cart[prod] ?: 0
                            Row(Modifier.fillMaxWidth().background(BgGray, RoundedCornerShape(8.dp)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) { Text(prod.name, fontWeight = FontWeight.Bold, fontSize = 13.sp); Text("Talla ${prod.size} • ${formatQ(prod.sellPrice)} (${prod.stock})", fontSize = 11.sp) }
                                TextButton(onClick = { if (qty > 1) cart = cart + (prod to qty - 1) else if (qty == 1) cart = cart - prod }) { Text("-") }
                                Text("$qty", fontWeight = FontWeight.Bold)
                                TextButton(onClick = { if (qty < prod.stock) cart = cart + (prod to qty + 1) }) { Text("+") }
                            }
                        }
                    }
                    Text("Total: ${formatQ(cart.entries.sumOf { (p, q) -> p.sellPrice * q })}", fontWeight = FontWeight.Bold, color = GreenIncome)
                } else {
                    OutlinedTextField(value = manualConcept, onValueChange = { manualConcept = it }, label = { Text("Descripción") }, singleLine = true)
                    OutlinedTextField(value = manualAmount, onValueChange = { manualAmount = it }, label = { Text("Total venta (Q)") }, singleLine = true)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Efectivo", "Transferencia", "Tarjeta").forEach { m -> FilterChip(selected = method == m, onClick = { method = m }, label = { Text(m, fontSize = 11.sp) }) }
                }
            }
        },
        confirmButton = { Button(colors = ButtonDefaults.buttonColors(containerColor = GreenIncome), enabled = if (mode == 0) cart.isNotEmpty() else (manualAmount.toDoubleOrNull() ?: 0.0) > 0, onClick = { if (mode == 0) onSaveCart(cart, method) else onSaveManual(manualConcept.ifBlank { "Venta calzado" }, manualAmount.toDoubleOrNull() ?: 0.0, method) }) { Text("Cobrar") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancelar") } })
}

@Composable
fun NewExpenseDialog(onClose: () -> Unit, onSave: (String, Double, String) -> Unit) {
    var concept by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var method by remember { mutableStateOf("Efectivo") }
    AlertDialog(onDismissRequest = onClose, title = { Text("Nuevo Gasto", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = concept, onValueChange = { concept = it }, label = { Text("Concepto del gasto") }, singleLine = true)
                OutlinedTextField(value = amount, onValueChange = { amount = it }, label = { Text("Monto (Q)") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Efectivo", "Transferencia").forEach { m -> FilterChip(selected = method == m, onClick = { method = m }, label = { Text(m) }) }
                }
            }
        },
        confirmButton = { Button(colors = ButtonDefaults.buttonColors(containerColor = RedExpense), enabled = (amount.toDoubleOrNull() ?: 0.0) > 0, onClick = { onSave(concept.ifBlank { "Gasto" }, amount.toDoubleOrNull() ?: 0.0, method) }) { Text("Guardar") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancelar") } })
}

@Composable
fun AddDebtDialog(onClose: () -> Unit, onSave: (DebtItem) -> Unit) {
    var client by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var detail by remember { mutableStateOf("") }
    var total by remember { mutableStateOf("") }
    var paid by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onClose, title = { Text("Nuevo Fiado", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = client, onValueChange = { client = it }, label = { Text("Cliente") }, singleLine = true)
                OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Teléfono") }, singleLine = true)
                OutlinedTextField(value = detail, onValueChange = { detail = it }, label = { Text("Zapatos llevados") }, singleLine = true)
                OutlinedTextField(value = total, onValueChange = { total = it }, label = { Text("Total deuda (Q)") }, singleLine = true)
                OutlinedTextField(value = paid, onValueChange = { paid = it }, label = { Text("Abono inicial (Q)") }, singleLine = true)
            }
        },
        confirmButton = { Button(enabled = client.isNotBlank() && (total.toDoubleOrNull() ?: 0.0) > 0, onClick = { onSave(DebtItem(clientName = client.trim(), phone = phone.trim(), detail = detail.trim(), total = total.toDoubleOrNull() ?: 0.0, paid = paid.toDoubleOrNull() ?: 0.0)) }) { Text("Guardar") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancelar") } })
}




