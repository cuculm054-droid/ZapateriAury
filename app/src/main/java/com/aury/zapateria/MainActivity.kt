package com.aury.zapateria

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aury.zapateria.data.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class AuryViewModel(private val dao:ProductDao):ViewModel() {
    val products=dao.all().stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),emptyList())
    fun add(p:Product)=viewModelScope.launch{dao.insert(p)}
}
class AuryFactory(private val dao:ProductDao):ViewModelProvider.Factory {
    override fun <T:ViewModel> create(c:Class<T>):T = AuryViewModel(dao) as T
}

class MainActivity:ComponentActivity(){
    override fun onCreate(b:Bundle?){super.onCreate(b)
        val dao=AppDatabase.get(this).productDao()
        setContent{AuryApp(dao)}
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun AuryApp(dao:ProductDao){
    val vm:AuryViewModel=viewModel(factory=AuryFactory(dao))
    val products by vm.products.collectAsState()
    var show by remember{mutableStateOf(false)}
    Scaffold(topBar={TopAppBar(title={Text("Zapatería AURY")})},
        floatingActionButton={FloatingActionButton(onClick={show=true}){Text("+")}}){pad->
        Column(Modifier.padding(pad).padding(16.dp)){
            Text("Inventario",style=MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(12.dp))
            Text("Productos: ${products.size}")
            Spacer(Modifier.height(12.dp))
            LazyColumn{items(products){p->
                Card(Modifier.fillMaxWidth().padding(vertical=5.dp)){
                    Column(Modifier.padding(14.dp)){
                        Text(p.name,style=MaterialTheme.typography.titleMedium)
                        Text("${p.category} • Talla ${p.size} • ${p.color}")
                        Text("Venta: Q${"%.2f".format(p.sellPrice)} • Existencia: ${p.stock}")
                    }
                }
            }}
        }
    }
    if(show) AddProductDialog({show=false}){vm.add(it);show=false}
}

@Composable fun AddProductDialog(onClose:()->Unit,onSave:(Product)->Unit){
    var name by remember{mutableStateOf("")}; var category by remember{mutableStateOf("Tacones")}
    var size by remember{mutableStateOf("")}; var color by remember{mutableStateOf("Negro")}
    var buy by remember{mutableStateOf("")}; var sell by remember{mutableStateOf("")}; var stock by remember{mutableStateOf("")}
    AlertDialog(onDismissRequest=onClose,title={Text("Nuevo producto")},
        text={Column{ listOf(
            Triple("Nombre",name){v:String->name=v},
            Triple("Categoría",category){v:String->category=v},
            Triple("Talla",size){v:String->size=v},
            Triple("Color",color){v:String->color=v},
            Triple("Precio compra",buy){v:String->buy=v},
            Triple("Precio venta",sell){v:String->sell=v},
            Triple("Existencia",stock){v:String->stock=v}
        ).forEach{(label,value,set)->TextField(value,set,label= {Text(label)},modifier=Modifier.fillMaxWidth())} }},
        confirmButton={Button(enabled=name.isNotBlank(),onClick={onSave(Product(name=name,category=category,size=size,color=color,buyPrice=buy.toDoubleOrNull()?:0.0,sellPrice=sell.toDoubleOrNull()?:0.0,stock=stock.toIntOrNull()?:0));}){Text("Guardar")}},
        dismissButton={TextButton(onClick=onClose){Text("Cancelar")}})
}
