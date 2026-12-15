package com.tamamusic.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.tamamusic.data.local.ListeningStatsStore
import com.tamamusic.domain.model.ListeningStatsCalculator
import com.tamamusic.domain.model.ListeningStatsSnapshot
import com.tamamusic.domain.model.StatsPeriod
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.ZoneId

class ListeningStatsViewModel(
    statsStore: ListeningStatsStore,
) : ViewModel() {

    private val zone: ZoneId = ZoneId.systemDefault()

    private val _period = MutableStateFlow(StatsPeriod.THIS_MONTH)
    val period: StateFlow<StatsPeriod> = _period.asStateFlow()

    val snapshot: StateFlow<ListeningStatsSnapshot> = combine(
        statsStore.bucketsFlow,
        _period,
    ) { buckets, selected ->
        ListeningStatsCalculator.snapshot(
            days = buckets,
            period = selected,
            zone = zone,
            nowMs = System.currentTimeMillis(),
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = ListeningStatsSnapshot.empty(
                StatsPeriod.THIS_MONTH,
                LocalDate.now(zone),
            ),
        )

    fun selectPeriod(period: StatsPeriod) {
        _period.value = period
    }

    companion object {
        fun factory(
            statsStore: ListeningStatsStore,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                ListeningStatsViewModel(statsStore) as T
        }
    }
}
