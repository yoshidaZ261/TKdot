package com.example.tkdot

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.tkdot.ui.EditorScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF73DFC1),
                    onPrimary = Color(0xFF092B23),
                    secondary = Color(0xFFF5BD67),
                    background = Color(0xFF111820),
                    surface = Color(0xFF18232E),
                    surfaceVariant = Color(0xFF253542),
                    onSurface = Color(0xFFEAF2F5),
                    onSurfaceVariant = Color(0xFFB8C9D1),
                )
            ) {
                EditorScreen(viewModel())
            }
        }
    }
}
