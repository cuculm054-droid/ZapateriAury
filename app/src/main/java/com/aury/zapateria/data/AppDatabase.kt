package com.aury.zapateria.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName="products")
data class Product(
    @PrimaryKey(autoGenerate=true) val id:Int=0,
    val name:String,
    val category:String,
    val size:String,
    val color:String,
    val buyPrice:Double,
    val sellPrice:Double,
    val stock:Int,
    val photoUri:String?=null
)

@Dao
interface ProductDao {
    @Query("SELECT * FROM products ORDER BY id DESC") fun all(): Flow<List<Product>>
    @Insert suspend fun insert(p:Product)
    @Update suspend fun update(p:Product)
    @Delete suspend fun delete(p:Product)
}

@Database(entities=[Product::class], version=1, exportSchema=false)
abstract class AppDatabase: RoomDatabase() {
    abstract fun productDao(): ProductDao
    companion object {
        @Volatile private var INSTANCE:AppDatabase?=null
        fun get(context:android.content.Context):AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(context.applicationContext,AppDatabase::class.java,"aury.db").build().also{INSTANCE=it}
            }
    }
}
