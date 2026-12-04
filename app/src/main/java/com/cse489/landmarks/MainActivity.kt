package com.cse489.landmarks

import android.os.Bundle
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.cse489.landmarks.data.VisitStatus
import com.cse489.landmarks.databinding.ActivityMainBinding
import com.cse489.landmarks.ui.ActivityFragment
import com.cse489.landmarks.ui.AddFragment
import com.cse489.landmarks.ui.LandmarksFragment
import com.cse489.landmarks.ui.MapFragment
import com.cse489.landmarks.ui.formatDistance
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private val vm: MainViewModel by viewModels()

    // tab id -> (fragment tag, how to build it)
    private val tabs = listOf(
        Triple(R.id.nav_map, "map") { MapFragment() },
        Triple(R.id.nav_landmarks, "landmarks") { LandmarksFragment() },
        Triple(R.id.nav_activity, "activity") { ActivityFragment() },
        Triple(R.id.nav_add, "add") { AddFragment() }
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setUpTabs(savedInstanceState == null)
        collectEvents()
        announceFinishedVisits()
        if (savedInstanceState == null) vm.refresh() // fetch fresh data on launch (cache shows instantly)
    }

    /** All 4 fragments stay alive; switching tabs only shows/hides them, so the map and scroll positions are kept. */
    private fun setUpTabs(firstLaunch: Boolean) {
        if (firstLaunch) {
            // add all four; hide every tab except the first in the SAME transaction
            supportFragmentManager.beginTransaction().apply {
                tabs.forEachIndexed { i, (_, tag, build) ->
                    val fragment = build()
                    add(R.id.container, fragment, tag)
                    if (i > 0) hide(fragment)
                }
            }.commitNow()
        }
        binding.bottomNav.setOnItemSelectedListener { item ->
            supportFragmentManager.beginTransaction().apply {
                tabs.forEach { (id, tag, _) ->
                    supportFragmentManager.findFragmentByTag(tag)?.let { if (id == item.itemId) show(it) else hide(it) }
                }
            }.commit()
            true
        }
    }

    /** Success -> Snackbar, error -> dialog, as the exam requires. */
    private fun collectEvents() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.events.collect { event ->
                    when (event) {
                        is UiEvent.Message -> Snackbar.make(binding.root, event.text, Snackbar.LENGTH_LONG)
                            .setAnchorView(binding.bottomNav).show()
                        is UiEvent.Error -> MaterialAlertDialogBuilder(this@MainActivity)
                            .setTitle("Something went wrong")
                            .setMessage(event.text)
                            .setPositiveButton("OK", null)
                            .show()
                        UiEvent.Created -> Unit // handled by AddFragment
                    }
                }
            }
        }
    }

    /**
     * The background worker finishes visits while we watch Room. When a visit changes to DONE or FAILED
     * we tell the user the distance (or the failure) once.
     */
    private fun announceFinishedVisits() {
        var previous: Map<Long, String>? = null // outside the lifecycle block so changes made while we were in the background are still announced
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.visits.collect { list ->
                    val before = previous
                    previous = list.associate { it.id to it.status }
                    if (before == null) return@collect // first emission = old history, do not announce
                    for (v in list) {
                        val old = before[v.id] ?: VisitStatus.QUEUED
                        if (old == v.status) continue
                        if (v.status == VisitStatus.DONE) {
                            Snackbar.make(binding.root, "Visited ${v.landmarkTitle}: ${formatDistance(v.distance)} away", Snackbar.LENGTH_LONG)
                                .setAnchorView(binding.bottomNav).show()
                        } else if (v.status == VisitStatus.FAILED) {
                            MaterialAlertDialogBuilder(this@MainActivity)
                                .setTitle("Visit failed")
                                .setMessage("${v.landmarkTitle}: ${v.error ?: "unknown error"}")
                                .setPositiveButton("OK", null)
                                .show()
                        }
                    }
                }
            }
        }
    }
}
