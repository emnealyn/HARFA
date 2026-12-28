package com.example.harpapp.initialization

import com.example.harpapp.domain.model.CatalogErrorCode

sealed interface AppInitializationState {
    data object Loading : AppInitializationState
    data object Ready : AppInitializationState
    sealed interface Error : AppInitializationState {
        data class Catalog(val code: CatalogErrorCode) : Error
        data object Unexpected : Error
    }
}
