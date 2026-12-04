package app.wuos.apps

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.ActivityResult

/**
 * Choosing a file (a photo, a song…) is done in Fold-Up, our files app; Android's
 * own picker only when Fold-Up is not on the phone. The file comes back read only.
 */
object FoldUp {
    /** « Choose a file » of [types] (images, music…), asked to Fold-Up first. */
    fun pick(context: Context, vararg types: String): Intent {
        val ask = Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(types.singleOrNull() ?: "*/*")
            .apply { if (types.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, types) }
        val foldUp = Intent(ask).setPackage(Family.FILES)
        return if (foldUp.resolveActivity(context.packageManager) != null) foldUp else ask
    }

    /** The file chosen, or null (nothing chosen). */
    fun picked(result: ActivityResult): Uri? {
        if (result.resultCode != Activity.RESULT_OK) return null
        val data = result.data ?: return null
        return data.data ?: data.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
    }
}
