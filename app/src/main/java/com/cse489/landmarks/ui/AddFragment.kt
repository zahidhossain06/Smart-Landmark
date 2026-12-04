package com.cse489.landmarks.ui

import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.cse489.landmarks.MainViewModel
import com.cse489.landmarks.UiEvent
import com.cse489.landmarks.data.LandmarkEntity
import com.cse489.landmarks.databinding.FragmentAddBinding
import com.cse489.landmarks.databinding.ItemDeletedBinding
import kotlinx.coroutines.launch

/** "Add/View": form for a new landmark on top, and the soft-deleted landmarks (with Restore) below. */
class AddFragment : Fragment() {
    private val vm: MainViewModel by activityViewModels()
    private var binding: FragmentAddBinding? = null
    private var pickedImage: Uri? = null

    // Fills lat/lon with the device GPS
    private val locationRequester = LocationRequester(this) { loc ->
        val b = binding ?: return@LocationRequester
        b.gpsButton.isEnabled = true
        if (loc != null) {
            b.lat.setText(loc.latitude.toString())
            b.lon.setText(loc.longitude.toString())
        } else {
            vm.showError("Could not get your GPS location. You can type the coordinates by hand.")
        }
    }

    // Android Photo Picker: needs no storage permission
    private val pickImage = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            pickedImage = uri
            binding?.preview?.setImageURI(uri)
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val b = FragmentAddBinding.inflate(inflater, container, false)
        binding = b

        b.gpsButton.setOnClickListener { b.gpsButton.isEnabled = false; locationRequester.request() }
        b.pickButton.setOnClickListener {
            pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        b.saveButton.setOnClickListener { submit(b) }

        val adapter = DeletedAdapter { vm.restore(it) }
        b.deletedList.layoutManager = LinearLayoutManager(requireContext())
        b.deletedList.adapter = adapter

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    vm.deleted.collect {
                        adapter.submitList(it)
                        b.deletedEmpty.visibility = if (it.isEmpty()) View.VISIBLE else View.GONE
                    }
                }
                launch {
                    vm.busy.collect {
                        b.saveButton.isEnabled = !it
                        b.progress.visibility = if (it) View.VISIBLE else View.GONE
                    }
                }
                launch { vm.events.collect { if (it == UiEvent.Created) clearForm(b) } }
            }
        }
        // "Auto-fetch GPS location for new entry": try as soon as the tab is built
        if (savedInstanceState == null) b.gpsButton.performClick()
        return b.root
    }

    private fun submit(b: FragmentAddBinding) {
        val title = b.title.text.toString().trim()
        val lat = b.lat.text.toString().toDoubleOrNull()
        val lon = b.lon.text.toString().toDoubleOrNull()
        b.title.error = if (title.isEmpty()) "Title is required" else null
        b.lat.error = if (lat == null || lat !in -90.0..90.0) "Latitude must be -90 to 90" else null
        b.lon.error = if (lon == null || lon !in -180.0..180.0) "Longitude must be -180 to 180" else null
        if (title.isEmpty() || lat == null || lon == null || b.lat.error != null || b.lon.error != null) return
        vm.create(title, lat, lon, pickedImage)
    }

    private fun clearForm(b: FragmentAddBinding) {
        b.title.text?.clear()
        b.preview.setImageDrawable(null)
        pickedImage = null
    }

    override fun onDestroyView() {
        binding = null
        super.onDestroyView()
    }
}

class DeletedAdapter(private val onRestore: (LandmarkEntity) -> Unit) :
    ListAdapter<LandmarkEntity, DeletedAdapter.Holder>(object : DiffUtil.ItemCallback<LandmarkEntity>() {
        override fun areItemsTheSame(a: LandmarkEntity, b: LandmarkEntity) = a.id == b.id
        override fun areContentsTheSame(a: LandmarkEntity, b: LandmarkEntity) = a == b
    }) {
    class Holder(val b: ItemDeletedBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemDeletedBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(h: Holder, position: Int) {
        val l = getItem(position)
        h.b.title.text = l.title
        h.b.restore.setOnClickListener { onRestore(l) }
    }
}
