package com.comics8.shared.ui.icons

import androidx.compose.material.icons.Icons
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ComicsExtendedIconsTest {
    @Test
    fun allExtendedIconsBuildValidNonEmptyVectors() {
        val autoMirroredIcons = listOf(
            Icons.AutoMirrored.Filled.ArrowForwardIos,
            Icons.AutoMirrored.Filled.MenuBook,
        )
        val regularIcons = listOf(
            Icons.Filled.AutoAwesome,
            Icons.Filled.BrokenImage,
            Icons.Filled.Cloud,
            Icons.Filled.CloudSync,
            Icons.Filled.Code,
            Icons.Filled.ContentCopy,
            Icons.Filled.ContentCut,
            Icons.Filled.Description,
            Icons.Filled.Devices,
            Icons.Filled.Dns,
            Icons.Filled.Download,
            Icons.Filled.DownloadDone,
            Icons.Filled.DragHandle,
            Icons.Filled.ErrorOutline,
            Icons.Filled.ExpandLess,
            Icons.Filled.ExpandMore,
            Icons.Filled.FileDownload,
            Icons.Filled.FileUpload,
            Icons.Filled.Folder,
            Icons.Filled.FolderOpen,
            Icons.Filled.History,
            Icons.Filled.Key,
            Icons.Filled.Language,
            Icons.Filled.Pause,
            Icons.Filled.Public,
            Icons.Filled.Save,
            Icons.Filled.Schedule,
            Icons.Filled.Storage,
            Icons.Filled.SwapVert,
            Icons.Filled.SystemUpdate,
            Icons.Filled.Visibility,
            Icons.Filled.VisibilityOff,
            Icons.Outlined.History,
            Icons.Outlined.StarBorder,
        )

        assertThat(autoMirroredIcons.size + regularIcons.size).isEqualTo(36)
        autoMirroredIcons.forEach { icon ->
            assertThat(icon.autoMirror).isTrue()
            assertThat(icon.root.size).isGreaterThan(0)
        }
        regularIcons.forEach { icon ->
            assertThat(icon.autoMirror).isFalse()
            assertThat(icon.root.size).isGreaterThan(0)
        }
    }
}
