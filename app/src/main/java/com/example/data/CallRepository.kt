package com.example.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.example.model.CallDirection
import com.example.model.CallLogDisplayItem
import com.example.model.CallMode
import com.example.model.CallStatus
import com.example.model.ContactItem
import com.example.model.SipAccount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.UUID

class CallRepository(
    private val context: Context,
    private val db: HACallingDatabase,
    private val vault: SecureCredentialVault
) {
    private val sipAccountDao = db.sipAccountDao()
    private val callLogDao = db.callLogDao()
    private val quickContactDao = db.quickContactDao()

    val sipAccounts: Flow<List<SipAccount>> = sipAccountDao.observeAll().map { list ->
        list.map { it.toDomain() }
    }

    val callLogs: Flow<List<CallLogDisplayItem>> = callLogDao.observeAll().map { list ->
        list.map { it.toDisplayItem() }
    }

    val quickContacts: Flow<List<ContactItem>> = quickContactDao.observeAll().map { list ->
        list.map { it.toDomain() }
    }

    suspend fun getAllSipAccountsOnce(): List<SipAccount> =
        sipAccountDao.getAllOnce().map { it.toDomain() }

    suspend fun getActiveSipAccountOnce(): SipAccount? =
        sipAccountDao.getActiveOnce()?.toDomain()

    suspend fun saveSipAccount(
        account: SipAccount,
        sipPassword: String,
        turnPassword: String
    ) {
        val normalized = if (account.id.isBlank()) {
            account.copy(id = UUID.randomUUID().toString())
        } else {
            account
        }
        val existing = sipAccountDao.getAllOnce()
        val shouldBeActive = normalized.isActive || existing.isEmpty()
        sipAccountDao.upsert(SipAccountEntity.fromDomain(normalized.copy(isActive = shouldBeActive)))
        if (shouldBeActive) {
            sipAccountDao.setActiveAccount(normalized.id)
        }
        if (sipPassword.isNotEmpty()) {
            vault.saveSipPassword(normalized.id, sipPassword)
        }
        if (turnPassword.isNotEmpty()) {
            vault.saveTurnPassword(normalized.id, turnPassword)
        }
    }

    suspend fun setActiveSipAccount(accountId: String) {
        sipAccountDao.setActiveAccount(accountId)
    }

    suspend fun deleteSipAccount(accountId: String) {
        sipAccountDao.deleteById(accountId)
        vault.deleteSipPassword(accountId)
        val remaining = sipAccountDao.getAllOnce()
        if (remaining.isNotEmpty() && remaining.none { it.isActive }) {
            sipAccountDao.setActiveAccount(remaining.first().id)
        }
    }

    fun getSipPassword(accountId: String): String = vault.getSipPassword(accountId)

    fun getTurnPassword(accountId: String): String = vault.getTurnPassword(accountId)

    suspend fun recordCallLog(
        remoteAddress: String,
        remoteName: String?,
        mode: CallMode,
        direction: CallDirection,
        status: CallStatus,
        statusDetail: String,
        simSlotLabel: String? = null,
        sipAccountLabel: String? = null,
        durationSeconds: Long = 0L
    ) {
        callLogDao.insert(
            CallLogEntity(
                remoteAddress = remoteAddress,
                remoteName = remoteName,
                mode = mode.name,
                direction = direction.name,
                status = status.name,
                statusDetail = statusDetail,
                simSlotLabel = simSlotLabel,
                sipAccountLabel = sipAccountLabel,
                durationSeconds = durationSeconds,
                timestampMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteCallLog(id: Long) {
        callLogDao.deleteById(id)
    }

    suspend fun clearCallLogs() {
        callLogDao.clearAll()
    }

    suspend fun saveQuickContact(
        id: String?,
        name: String,
        phoneNumber: String,
        sipUri: String?,
        isFavorite: Boolean
    ) {
        val contactId = id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        quickContactDao.upsert(
            QuickContactEntity(
                id = contactId,
                name = name.trim(),
                phoneNumber = phoneNumber.trim(),
                sipUri = sipUri?.trim()?.takeIf { it.isNotBlank() },
                label = if (!sipUri.isNullOrBlank()) "Hybrid SIM/SIP" else "Quick Dial",
                isFavorite = isFavorite
            )
        )
    }

    suspend fun deleteQuickContact(id: String) {
        quickContactDao.deleteById(id)
    }

    suspend fun loadDeviceContacts(): List<ContactItem> = withContext(Dispatchers.IO) {
        val hasContacts = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasContacts) return@withContext emptyList()

        val result = mutableListOf<ContactItem>()
        val seenKeys = HashSet<String>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.STARRED
        )
        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val starIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.STARRED)
                while (cursor.moveToNext() && result.size < 400) {
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx)?.trim().orEmpty() else ""
                    val num = if (numIdx >= 0) cursor.getString(numIdx)?.trim().orEmpty() else ""
                    if (num.isBlank()) continue
                    val normalizedKey = "${name.lowercase()}_${num.replace(Regex("[^+0-9]"), "")}"
                    if (!seenKeys.add(normalizedKey)) continue
                    val contactId = if (idIdx >= 0) cursor.getString(idIdx).orEmpty() else normalizedKey
                    val starred = if (starIdx >= 0) cursor.getInt(starIdx) == 1 else false
                    result.add(
                        ContactItem(
                            id = "sys_$contactId",
                            name = name.ifBlank { num },
                            phoneNumber = num,
                            sipUri = null,
                            label = "Device Contact",
                            isFavorite = starred,
                            isLocalQuickContact = false
                        )
                    )
                }
            }
        } catch (_: Throwable) {
            // Return what we safely loaded
        }
        result
    }
}
