package com.cse489.landmarks

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cse489.landmarks.data.ApiException
import com.cse489.landmarks.data.LandmarkEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.IOException

/** One-shot messages for the UI: Message -> Snackbar, Error -> dialog, Created -> clear the add form. */
sealed class UiEvent {
    data class Message(val text: String) : UiEvent()
    data class Error(val text: String) : UiEvent()
    object Created : UiEvent()
}

/** One ViewModel shared by all four tabs (via activityViewModels) so they see the same data. */
class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = (app as App).repository

    // ----- state the screens observe -----
    val minScore = MutableStateFlow(Double.NEGATIVE_INFINITY) // no filter until the user types a minimum (scores can be negative)
    val sortDescending = MutableStateFlow(true)
    val refreshing = MutableStateFlow(false)
    val busy = MutableStateFlow(false) // true while creating a landmark

    val allLandmarks = repo.landmarks.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val deleted = repo.deletedLandmarks.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val visits = repo.visits.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Filter by minimum score, then sort by score. Recomputed whenever any of the 3 inputs change. */
    val shownLandmarks = combine(allLandmarks, minScore, sortDescending) { list, min, desc ->
        val filtered = list.filter { it.score >= min }
        if (desc) filtered.sortedByDescending { it.score } else filtered.sortedBy { it.score }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 8)
    val events = _events.asSharedFlow()

    private fun Throwable.userMessage() = when (this) {
        is java.net.UnknownHostException -> "No internet connection (the server name could not be looked up)."
        is java.net.ConnectException, is java.net.SocketTimeoutException ->
            "Could not reach the server (${javaClass.simpleName}). If other apps have internet, the server may be " +
                "blocking this network - switch to mobile data and try again."
        is IOException -> "Network error while talking to the server: ${javaClass.simpleName}: $message"
        is ApiException -> message ?: "Server error"
        else -> "Unexpected problem: ${message ?: javaClass.simpleName}"
    }

    // ----- actions -----

    fun refresh() = viewModelScope.launch {
        refreshing.value = true
        try {
            repo.refreshLandmarks()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Offline is not an error: we simply keep showing the Room cache.
            if (e is IOException) _events.emit(UiEvent.Message("Offline - showing saved data"))
            else _events.emit(UiEvent.Error(e.userMessage()))
        } finally {
            refreshing.value = false
        }
    }

    fun visit(landmark: LandmarkEntity, lat: Double, lon: Double) = viewModelScope.launch {
        repo.queueVisit(landmark, lat, lon)
        _events.emit(UiEvent.Message("Visit to ${landmark.title} saved - sending in background"))
    }

    fun delete(landmark: LandmarkEntity) = viewModelScope.launch {
        try {
            repo.deleteLandmark(landmark.id)
            _events.emit(UiEvent.Message("Deleted ${landmark.title} (restore it from the Add/View tab)"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _events.emit(UiEvent.Error("Could not delete: ${e.userMessage()}"))
        }
    }

    fun restore(landmark: LandmarkEntity) = viewModelScope.launch {
        try {
            repo.restoreLandmark(landmark.id)
            _events.emit(UiEvent.Message("Restored ${landmark.title}"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _events.emit(UiEvent.Error("Could not restore: ${e.userMessage()}"))
        }
    }

    fun create(title: String, lat: Double, lon: Double, image: Uri?) = viewModelScope.launch {
        busy.value = true
        try {
            repo.createLandmark(title, lat, lon, image)
            _events.emit(UiEvent.Message("Landmark created"))
            _events.emit(UiEvent.Created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _events.emit(UiEvent.Error("Could not create landmark: ${e.userMessage()}"))
        } finally {
            busy.value = false
        }
    }

    fun showError(text: String) {
        _events.tryEmit(UiEvent.Error(text))
    }
}
