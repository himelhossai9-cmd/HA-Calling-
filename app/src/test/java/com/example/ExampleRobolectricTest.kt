package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.SecureCredentialVault
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("HA Calling", appName)
  }

  @Test
  fun `credential vault stores and retrieves password`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val vault = SecureCredentialVault(context)
    vault.saveSipPassword("acct-1", "s3cr3t!Sip")
    assertEquals("s3cr3t!Sip", vault.getSipPassword("acct-1"))
    vault.deleteSipPassword("acct-1")
    assertEquals("", vault.getSipPassword("acct-1"))
  }
}
