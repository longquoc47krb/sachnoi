package app.sachnoi.core.data.ai

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/** An AI task in progress: what it does and how far it is (null: not known yet). */
data class AiTask(
    val label: String,
    val progress: Float? = null,
)

/**
 * The AI work running now (spelling check, dictionary transliteration, also in the background when
 * a book is first opened), so any screen can show a progress bar for it.
 */
@Singleton
class AiActivity
    @Inject
    constructor() {
        private val _current = MutableStateFlow<AiTask?>(null)
        val current: StateFlow<AiTask?> = _current.asStateFlow()

        /** Runs [block] shown as [label]; it reports progress (0..1) through the function it is given. */
        suspend fun <T> track(
            label: String,
            block: suspend (progress: (Float) -> Unit) -> T,
        ): T {
            _current.value = AiTask(label)
            try {
                return block { p -> _current.update { it?.copy(progress = p.coerceIn(0f, 1f)) } }
            } finally {
                _current.value = null
            }
        }
    }
