package org.smartiscan.themepicker

import android.net.Uri

/** The sound provider of the desktop (content://org.smartiscan.theme/sound/<key>, THEME-SPEC 6): its authority and URIs. */
object ThemeSounds {
    const val AUTHORITY = "org.smartiscan.theme"

    fun uri(key: String): Uri = Uri.Builder().scheme("content").authority(AUTHORITY).appendPath("sound").appendPath(key).build()
}
