package com.comics8.shared.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.comics8.core.model.ArtistRef
import com.comics8.shared.ui.theme.AppTheme
import com.comics8.shared.ui.theme.LocalStrings

@Composable
fun ArtistPickDialog(
    artists: List<ArtistRef>,
    onPick: (ArtistRef) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalStrings.current
    AppDialog(
        onDismissRequest = onDismiss,
        title = strings.titlePickArtist,
        confirmButton = {
            AppSecondaryButton(onClick = onDismiss) {
                Text(strings.actionCancel)
            }
        },
    ) {
        LazyColumn {
            items(artists.distinctBy { it.slug }, key = { it.slug }) { artist ->
                Text(
                    text = artist.displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(AppTheme.shapes.compactControl)
                        .clickable { onPick(artist) }
                        .padding(horizontal = 4.dp, vertical = 10.dp),
                )
            }
        }
    }
}
