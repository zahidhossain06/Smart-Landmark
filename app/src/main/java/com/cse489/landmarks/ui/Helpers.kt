package com.cse489.landmarks.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.location.Location
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Maps a score to a colour: lowest score = red (hue 0), highest = green (hue 120). */
object ScoreColor {
    fun of(score: Double, min: Double, max: Double): Int {
        val t = if (max > min) ((score - min) / (max - min)).toFloat().coerceIn(0f, 1f) else 0.5f
        return Color.HSVToColor(floatArrayOf(120f * t, 0.85f, 0.85f))
    }
}

fun formatTime(millis: Long): String =
    SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date(millis))

fun formatDistance(meters: Double?): String = when {
    meters == null -> "-"
    meters >= 1000 -> String.format(Locale.US, "%.2f km", meters / 1000)
    else -> String.format(Locale.US, "%.0f m", meters)
}

/**
 * Asks for location permission (if needed) and then returns ONE fresh GPS fix.
 * Create it as a property of a Fragment (registerForActivityResult must run before the fragment starts).
 */
class LocationRequester(
    private val fragment: Fragment,
    private val onResult: (Location?) -> Unit
) {
    private val launcher = fragment.registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.any { it }) fetch() else onResult(null)
    }

    fun request() {
        val ctx = fragment.requireContext()
        if (hasPermission(ctx)) fetch()
        else launcher.launch(
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        )
    }

    private fun hasPermission(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission") // permission was checked/granted just before calling this
    private fun fetch() {
        val client = LocationServices.getFusedLocationProviderClient(fragment.requireContext())
        client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
            .addOnSuccessListener { loc ->
                if (loc != null) onResult(loc)
                else client.lastLocation // no fresh fix: fall back to the last known one
                    .addOnSuccessListener { onResult(it) }
                    .addOnFailureListener { onResult(null) }
            }
            .addOnFailureListener { onResult(null) }
    }
}
