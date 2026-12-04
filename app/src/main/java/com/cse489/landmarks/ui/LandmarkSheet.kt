package com.cse489.landmarks.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.activityViewModels
import coil.load
import com.cse489.landmarks.MainViewModel
import com.cse489.landmarks.data.Network
import com.cse489.landmarks.databinding.SheetLandmarkBinding
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Details popup used by BOTH the map (marker click) and the list (row click). Also hosts Visit and Delete. */
class LandmarkSheet : BottomSheetDialogFragment() {
    private val vm: MainViewModel by activityViewModels()
    private var binding: SheetLandmarkBinding? = null

    // GPS for the visit: when the fix arrives we queue the visit (works offline too)
    private val locationRequester = LocationRequester(this) { location ->
        val landmark = currentLandmark()
        when {
            landmark == null -> dismiss()
            location == null -> vm.showError("Could not get your GPS location. Turn on location services and try again.")
            else -> {
                vm.visit(landmark, location.latitude, location.longitude)
                dismiss()
            }
        }
    }

    private fun currentLandmark() = vm.allLandmarks.value.firstOrNull { it.id == requireArguments().getInt(ARG_ID) }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val b = SheetLandmarkBinding.inflate(inflater, container, false)
        binding = b
        // The landmark may have vanished (deleted elsewhere): never crash, just close.
        val l = currentLandmark() ?: run { dismiss(); return b.root }

        b.title.text = l.title
        b.score.text = "Score: %.1f".format(l.score)
        b.details.text = "Visits: ${l.visitCount}   |   Avg distance: ${formatDistance(l.avgDistance)}\n" +
            "Location: %.5f, %.5f".format(l.lat, l.lon)
        b.image.load(Network.imageUrl(l.image)) {
            placeholder(android.R.drawable.ic_menu_gallery)
            error(android.R.drawable.ic_menu_gallery)
        }
        b.visitButton.setOnClickListener { locationRequester.request() }
        b.deleteButton.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Delete landmark?")
                .setMessage("\"${l.title}\" will be hidden. You can restore it from the Add/View tab.")
                .setPositiveButton("Delete") { _, _ -> vm.delete(l); dismiss() }
                .setNegativeButton("Cancel", null)
                .show()
        }
        return b.root
    }

    override fun onDestroyView() {
        binding = null
        super.onDestroyView()
    }

    companion object {
        private const val ARG_ID = "id"
        fun show(fm: FragmentManager, landmarkId: Int) {
            LandmarkSheet().apply { arguments = bundleOf(ARG_ID to landmarkId) }.show(fm, "sheet")
        }
    }
}
