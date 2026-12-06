package com.gpudm.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gpudm.gpu.GpuInfoReader
import com.gpudm.gpu.GpuReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class DashboardViewModel(app: Application) : AndroidViewModel(app) {
    private val _report = MutableStateFlow<GpuReport?>(null)
    val report: StateFlow<GpuReport?> = _report.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    init { refresh() }

    fun refresh() {
        if (_loading.value) return
        _loading.value = true
        viewModelScope.launch(Dispatchers.IO) {
            _report.value = GpuInfoReader.collect(getApplication())
            _loading.value = false
        }
    }
}
