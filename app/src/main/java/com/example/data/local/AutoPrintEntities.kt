package com.example.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

enum class AutoPrintOrderStatus(val label: String) {
    AWAITING_PAYMENT("Awaiting Counter Payment"),
    PRINTING("Printing via USB"),
    COMPLETED("Completed"),
    FAILED("Print Failed"),
    CANCELLED("Cancelled")
}

enum class AutoPrintJobType(val label: String) {
    A4_DOCUMENT("A4 Print"),
    PASSPORT_PHOTO("Passport Size Photo"),
    ID_CARD("ID Card Print")
}

@Entity(tableName = "auto_print_orders")
data class AutoPrintOrderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val orderCode: String,
    val shopName: String,
    val customerName: String,
    val originalFileName: String,
    val localFilePath: String,
    val mimeType: String,
    val jobType: String,           // AutoPrintJobType.name
    val colorMode: String,         // "COLOR" or "BLACK_AND_WHITE"
    val pageCount: Int,
    val copies: Int,
    val rotationDegrees: Int = 0,
    val scaleMode: String = "FIT_TO_PAGE",
    val unitPriceInr: Double,
    val totalPriceInr: Double,
    val paymentMethod: String = "PAY_AT_COUNTER_ONLY",
    val paymentConfirmed: Boolean = false,
    val status: String = AutoPrintOrderStatus.AWAITING_PAYMENT.name,
    val statusMessage: String = "Waiting for counter payment confirmation",
    val printerName: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long = 0L
)

@Dao
interface AutoPrintOrderDao {
    @Query("SELECT * FROM auto_print_orders ORDER BY createdAt DESC")
    fun observeAllOrders(): Flow<List<AutoPrintOrderEntity>>

    @Query("SELECT * FROM auto_print_orders WHERE id = :id LIMIT 1")
    suspend fun getOrderById(id: Long): AutoPrintOrderEntity?

    @Query("SELECT * FROM auto_print_orders WHERE orderCode = :code LIMIT 1")
    suspend fun getOrderByCode(code: String): AutoPrintOrderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrder(order: AutoPrintOrderEntity): Long

    @Query(
        "UPDATE auto_print_orders SET status = :status, statusMessage = :message, " +
            "paymentConfirmed = :paymentConfirmed, printerName = :printerName, completedAt = :completedAt " +
            "WHERE id = :id"
    )
    suspend fun updateOrderProgress(
        id: Long,
        status: String,
        message: String,
        paymentConfirmed: Boolean,
        printerName: String,
        completedAt: Long
    )

    @Query("DELETE FROM auto_print_orders WHERE id = :id")
    suspend fun deleteOrderById(id: Long)

    @Query("DELETE FROM auto_print_orders WHERE status IN ('COMPLETED', 'CANCELLED', 'FAILED')")
    suspend fun clearFinishedOrders()
}
