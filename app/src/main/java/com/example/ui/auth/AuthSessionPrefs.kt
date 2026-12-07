package com.example.ui.auth

import android.content.Context

/**
 * Stores strictly non-sensitive session preferences (explicit logout state & last chosen role).
 * Authentication tokens remain securely managed by Firebase Auth & Google Credential Manager.
 */
object AuthSessionPrefs {
  private const val PREFS_NAME = "pamsimas_auth_session"
  private const val KEY_EXPLICITLY_LOGGED_OUT = "explicitly_logged_out"
  private const val KEY_LAST_LOGIN_ROLE = "last_login_role"

  private fun prefs(context: Context) =
    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  fun isExplicitlyLoggedOut(context: Context): Boolean =
    prefs(context).getBoolean(KEY_EXPLICITLY_LOGGED_OUT, false)

  fun setExplicitlyLoggedOut(context: Context, loggedOut: Boolean) {
    prefs(context).edit().putBoolean(KEY_EXPLICITLY_LOGGED_OUT, loggedOut).apply()
  }

  fun getLastLoginRole(context: Context): String {
    val saved = prefs(context).getString(KEY_LAST_LOGIN_ROLE, "pelanggan") ?: "pelanggan"
    return when (saved) {
      "admin_super", "super_admin" -> "admin_super"
      "admin" -> "admin"
      else -> "pelanggan"
    }
  }

  fun setLastLoginRole(context: Context, role: String) {
    val normalized = when (role) {
      "admin_super", "super_admin" -> "admin_super"
      "admin" -> "admin"
      else -> "pelanggan"
    }
    prefs(context).edit().putString(KEY_LAST_LOGIN_ROLE, normalized).apply()
  }
}
