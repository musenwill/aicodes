package io.github.musenwill.calc24

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.musenwill.calc24.ui.Calc24App
import io.github.musenwill.calc24.ui.Calc24Theme
import java.io.IOException

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // The table is loaded once, synchronously, before the first frame (promote.md 3.3, 6.1).
        val table = try {
            AnswerTable.load(assets.open(ASSET_NAME).bufferedReader())
        } catch (e: IOException) {
            null
        } catch (e: InvalidAnswerTableException) {
            null
        }
        if (table == null) {
            showError()
            return
        }

        val viewModel: GameViewModel by viewModels {
            viewModelFactory {
                initializer { GameViewModel(createSavedStateHandle(), table) }
            }
        }
        setContent { Calc24App(viewModel) }
    }

    /** Full-screen error page with nothing to interact with (promote.md 6.9). */
    private fun showError() {
        setContent {
            Calc24Theme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("答案表加载失败")
                    }
                }
            }
        }
    }

    private companion object {
        const val ASSET_NAME = "solutions.txt"
    }
}
