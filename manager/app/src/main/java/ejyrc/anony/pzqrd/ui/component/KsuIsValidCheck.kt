package ejyrc.anony.pzqrd.ui.component

import androidx.compose.runtime.Composable
import ejyrc.anony.pzqrd.domain.model.KernelStatus

@Composable
inline fun KsuIsValid(
    status: KernelStatus,
    content: @Composable () -> Unit,
) {
    if (status.isFullFeatured) {
        content()
    }
}
