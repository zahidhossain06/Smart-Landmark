package com.cse489.landmarks.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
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
import com.cse489.landmarks.data.VisitEntity
import com.cse489.landmarks.data.VisitStatus
import com.cse489.landmarks.databinding.FragmentActivityBinding
import com.cse489.landmarks.databinding.ItemVisitBinding
import kotlinx.coroutines.launch

/** Visit history: landmark name, visit time, distance (or the current state while it is still in flight). */
class ActivityFragment : Fragment() {
    private val vm: MainViewModel by activityViewModels()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val b = FragmentActivityBinding.inflate(inflater, container, false)
        val adapter = VisitAdapter()
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.visits.collect {
                    adapter.submitList(it)
                    b.empty.visibility = if (it.isEmpty()) View.VISIBLE else View.GONE
                }
            }
        }
        return b.root
    }
}

class VisitAdapter : ListAdapter<VisitEntity, VisitAdapter.Holder>(object : DiffUtil.ItemCallback<VisitEntity>() {
    override fun areItemsTheSame(a: VisitEntity, b: VisitEntity) = a.id == b.id
    override fun areContentsTheSame(a: VisitEntity, b: VisitEntity) = a == b
}) {
    class Holder(val b: ItemVisitBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemVisitBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(h: Holder, position: Int) {
        val v = getItem(position)
        h.b.name.text = v.landmarkTitle
        h.b.time.text = formatTime(v.createdAt)
        h.b.distance.text = when (v.status) {
            VisitStatus.DONE -> formatDistance(v.distance)
            VisitStatus.QUEUED -> "Queued (waiting for internet)"
            VisitStatus.PENDING -> "Processing..."
            else -> "Failed: ${v.error ?: "error"}"
        }
    }
}
