package com.cse489.landmarks.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.cse489.landmarks.MainViewModel
import com.cse489.landmarks.data.LandmarkEntity
import com.cse489.landmarks.data.Network
import com.cse489.landmarks.databinding.FragmentLandmarksBinding
import com.cse489.landmarks.databinding.ItemLandmarkBinding
import kotlinx.coroutines.launch

class LandmarksFragment : Fragment() {
    private val vm: MainViewModel by activityViewModels()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val b = FragmentLandmarksBinding.inflate(inflater, container, false)

        val adapter = LandmarkAdapter { LandmarkSheet.show(childFragmentManager, it.id) }
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter

        // Filter: minimum score typed by the user (blank = no filter)
        b.minScore.doAfterTextChanged { vm.minScore.value = it?.toString()?.toDoubleOrNull() ?: Double.NEGATIVE_INFINITY }
        // Sort: toggle highest-first / lowest-first
        b.sortButton.setOnClickListener { vm.sortDescending.value = !vm.sortDescending.value }
        b.swipe.setOnRefreshListener { vm.refresh() }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    vm.shownLandmarks.collect {
                        adapter.submitList(it)
                        b.empty.visibility = if (it.isEmpty()) View.VISIBLE else View.GONE
                    }
                }
                launch { vm.sortDescending.collect { b.sortButton.text = if (it) "Score: high to low" else "Score: low to high" } }
                launch { vm.refreshing.collect { b.swipe.isRefreshing = it } }
            }
        }
        return b.root
    }
}

class LandmarkAdapter(private val onClick: (LandmarkEntity) -> Unit) :
    ListAdapter<LandmarkEntity, LandmarkAdapter.Holder>(object : DiffUtil.ItemCallback<LandmarkEntity>() {
        override fun areItemsTheSame(a: LandmarkEntity, b: LandmarkEntity) = a.id == b.id
        override fun areContentsTheSame(a: LandmarkEntity, b: LandmarkEntity) = a == b
    }) {

    class Holder(val b: ItemLandmarkBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemLandmarkBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(h: Holder, position: Int) {
        val l = getItem(position)
        h.b.title.text = l.title
        h.b.score.text = "Score: %.1f".format(l.score)
        h.b.meta.text = "${l.visitCount} visits"
        h.b.image.load(Network.imageUrl(l.image)) {
            placeholder(android.R.drawable.ic_menu_gallery)
            error(android.R.drawable.ic_menu_gallery)
        }
        h.b.root.setOnClickListener { onClick(l) }
    }
}
