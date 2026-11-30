package com.example.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.model.CallDirection
import com.example.model.CallLogDisplayItem
import com.example.model.CallMode
import com.example.model.CallStatus
import com.example.model.ContactItem
import com.example.model.SipAccount
import com.example.model.SipTransport
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "sip_accounts")
data class SipAccountEntity(
    @PrimaryKey val id: String,
    val label: String,
    val username: String,
    val authUsername: String,
    val domain: String,
    val port: Int,
    val outboundProxy: String,
    val transport: String,
    val stunServer: String,
    val turnServer: String,
    val turnUsername: String,
    val keepAliveIntervalSec: Int,
    val registerExpirySec: Int,
    val isActive: Boolean
) {
    fun toDomain(): SipAccount = SipAccount(
        id = id,
        label = label,
        username = username,
        authUsername = authUsername,
        domain = domain,
        port = port,
        outboundProxy = outboundProxy,
        transport = SipTransport.entries.firstOrNull { it.name == transport } ?: SipTransport.UDP,
        stunServer = stunServer,
        turnServer = turnServer,
        turnUsername = turnUsername,
        keepAliveIntervalSec = keepAliveIntervalSec,
        registerExpirySec = registerExpirySec,
        isActive = isActive
    )

    companion object {
        fun fromDomain(account: SipAccount): SipAccountEntity = SipAccountEntity(
            id = account.id,
            label = account.label,
            username = account.username,
            authUsername = account.authUsername,
            domain = account.domain,
            port = account.port,
            outboundProxy = account.outboundProxy,
            transport = account.transport.name,
            stunServer = account.stunServer,
            turnServer = account.turnServer,
            turnUsername = account.turnUsername,
            keepAliveIntervalSec = account.keepAliveIntervalSec,
            registerExpirySec = account.registerExpirySec,
            isActive = account.isActive
        )
    }
}

@Entity(tableName = "call_logs")
data class CallLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val remoteAddress: String,
    val remoteName: String?,
    val mode: String,
    val direction: String,
    val status: String,
    val statusDetail: String,
    val simSlotLabel: String?,
    val sipAccountLabel: String?,
    val durationSeconds: Long,
    val timestampMs: Long
) {
    fun toDisplayItem(): CallLogDisplayItem = CallLogDisplayItem(
        id = id,
        remoteAddress = remoteAddress,
        remoteName = remoteName,
        mode = CallMode.entries.firstOrNull { it.name == mode } ?: CallMode.SIM,
        direction = CallDirection.entries.firstOrNull { it.name == direction } ?: CallDirection.OUTGOING,
        status = CallStatus.entries.firstOrNull { it.name == status } ?: CallStatus.COMPLETED,
        statusDetail = statusDetail,
        simSlotLabel = simSlotLabel,
        sipAccountLabel = sipAccountLabel,
        durationSeconds = durationSeconds,
        timestampMs = timestampMs
    )
}

@Entity(tableName = "quick_contacts")
data class QuickContactEntity(
    @PrimaryKey val id: String,
    val name: String,
    val phoneNumber: String,
    val sipUri: String?,
    val label: String,
    val isFavorite: Boolean
) {
    fun toDomain(): ContactItem = ContactItem(
        id = id,
        name = name,
        phoneNumber = phoneNumber,
        sipUri = sipUri,
        label = label,
        isFavorite = isFavorite,
        isLocalQuickContact = true
    )
}

@Dao
interface SipAccountDao {
    @Query("SELECT * FROM sip_accounts ORDER BY isActive DESC, label ASC")
    fun observeAll(): Flow<List<SipAccountEntity>>

    @Query("SELECT * FROM sip_accounts")
    suspend fun getAllOnce(): List<SipAccountEntity>

    @Query("SELECT * FROM sip_accounts WHERE isActive = 1 LIMIT 1")
    suspend fun getActiveOnce(): SipAccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(account: SipAccountEntity)

    @Query("UPDATE sip_accounts SET isActive = CASE WHEN id = :accountId THEN 1 ELSE 0 END")
    suspend fun setActiveAccount(accountId: String)

    @Query("DELETE FROM sip_accounts WHERE id = :accountId")
    suspend fun deleteById(accountId: String)
}

@Dao
interface CallLogDao {
    @Query("SELECT * FROM call_logs ORDER BY timestampMs DESC LIMIT 200")
    fun observeAll(): Flow<List<CallLogEntity>>

    @Insert
    suspend fun insert(entry: CallLogEntity): Long

    @Query("DELETE FROM call_logs WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM call_logs")
    suspend fun clearAll()
}

@Dao
interface QuickContactDao {
    @Query("SELECT * FROM quick_contacts ORDER BY isFavorite DESC, name ASC")
    fun observeAll(): Flow<List<QuickContactEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(contact: QuickContactEntity)

    @Query("DELETE FROM quick_contacts WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Database(
    entities = [SipAccountEntity::class, CallLogEntity::class, QuickContactEntity::class],
    version = 1,
    exportSchema = false
)
abstract class HACallingDatabase : RoomDatabase() {
    abstract fun sipAccountDao(): SipAccountDao
    abstract fun callLogDao(): CallLogDao
    abstract fun quickContactDao(): QuickContactDao

    companion object {
        @Volatile
        private var INSTANCE: HACallingDatabase? = null

        fun getInstance(context: Context): HACallingDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    HACallingDatabase::class.java,
                    "ha_calling_db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
