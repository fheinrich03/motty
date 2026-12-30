package dev.motty.ui.placeholder

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.motty.nav.Route
import dev.motty.ui.common.MottyScaffold

/** Stand-in for a destination whose layout is not built yet. */
@Composable
fun ComingScreen(route: Route, onBack: () -> Unit) {
    MottyScaffold(route, onBack = onBack) { padding ->
        Text(
            "Mirrors Moshi's ${route.moshi}.",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
        )
    }
}
