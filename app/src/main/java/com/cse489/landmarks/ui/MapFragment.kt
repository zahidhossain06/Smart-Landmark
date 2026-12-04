package com.cse489.landmarks.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.cse489.landmarks.MainViewModel
import com.cse489.landmarks.R
import com.cse489.landmarks.data.LandmarkEntity
import com.cse489.landmarks.databinding.FragmentMapBinding
import kotlinx.coroutines.launch
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.Marker

class MapFragment : Fragment() {
    private val vm: MainViewModel by activityViewModels()
    private var binding: FragmentMapBinding? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val b = FragmentMapBinding.inflate(inflater, container, false)
        binding = b
        b.map.setTileSource(TileSourceFactory.MAPNIK)
        b.map.setMultiTouchControls(true)
        b.map.controller.setZoom(7.0)
        // centre of Bangladesh; posted so it runs after the view has a size (otherwise the centre is off)
        b.map.post { b.map.controller.setCenter(GeoPoint(23.685, 90.3563)) }
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.allLandmarks.collect { drawMarkers(it) }
            }
        }
    }

    private fun drawMarkers(list: List<LandmarkEntity>) {
        val map = binding?.map ?: return
        map.overlays.clear()
        val min = list.minOfOrNull { it.score } ?: 0.0
        val max = list.maxOfOrNull { it.score } ?: 0.0
        for (l in list) {
            if (l.lat == 0.0 && l.lon == 0.0) continue // missing/broken coordinates: no pin in the Atlantic
            val pin = ContextCompat.getDrawable(requireContext(), R.drawable.ic_pin)!!.mutate()
            pin.setTint(ScoreColor.of(l.score, min, max)) // colour reflects score: red = low, green = high
            Marker(map).apply {
                position = GeoPoint(l.lat, l.lon)
                title = l.title
                icon = pin
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                setOnMarkerClickListener { _, _ ->
                    LandmarkSheet.show(childFragmentManager, l.id) // details on click
                    true
                }
            }.also { map.overlays.add(it) }
        }
        map.invalidate()
    }

    override fun onResume() {
        super.onResume()
        binding?.map?.onResume()
    }

    override fun onPause() {
        binding?.map?.onPause()
        super.onPause()
    }

    override fun onDestroyView() {
        binding?.map?.onDetach()
        binding = null
        super.onDestroyView()
    }
}
