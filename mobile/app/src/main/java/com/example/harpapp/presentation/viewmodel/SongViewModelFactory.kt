package com.example.harpapp.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.harpapp.domain.repository.AudioPlayer
import com.example.harpapp.domain.repository.InstrumentRepository
import com.example.harpapp.domain.usecase.AnalyzeTuningUseCase
import com.example.harpapp.domain.usecase.DeleteSongProgressUseCase
import com.example.harpapp.domain.usecase.GetSongProgressUseCase
import com.example.harpapp.domain.usecase.GetSongTuningUseCase
import com.example.harpapp.domain.usecase.GetSongUseCase
import com.example.harpapp.domain.usecase.PrepareLessonUseCase
import com.example.harpapp.domain.usecase.SaveLessonAttemptUseCase
import com.example.harpapp.domain.usecase.SaveSongProgressUseCase

class SongViewModelFactory(
    private val getSongUseCase: GetSongUseCase,
    private val prepareLessonUseCase: PrepareLessonUseCase,
    private val getSongProgressUseCase: GetSongProgressUseCase,
    private val deleteSongProgressUseCase: DeleteSongProgressUseCase,
    private val saveSongProgressUseCase: SaveSongProgressUseCase,
    private val audioPlayer: AudioPlayer,
    private val instrumentRepository: InstrumentRepository,
    private val getSongTuningUseCase: GetSongTuningUseCase,
    private val analyzeTuningUseCase: AnalyzeTuningUseCase,
    private val saveLessonAttemptUseCase: SaveLessonAttemptUseCase
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(SongViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return SongViewModel(
                getSongUseCase = getSongUseCase,
                prepareLessonUseCase = prepareLessonUseCase,
                getSongProgressUseCase = getSongProgressUseCase,
                deleteSongProgressUseCase = deleteSongProgressUseCase,
                saveSongProgressUseCase = saveSongProgressUseCase,
                audioPlayer = audioPlayer,
                instrumentRepository = instrumentRepository,
                getSongTuningUseCase = getSongTuningUseCase,
                analyzeTuningUseCase = analyzeTuningUseCase,
                saveLessonAttemptUseCase = saveLessonAttemptUseCase
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
