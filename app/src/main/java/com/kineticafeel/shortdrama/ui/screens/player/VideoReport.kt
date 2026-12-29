package com.kineticafeel.shortdrama.ui.screens.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.kineticafeel.shortdrama.BuildConfig
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.ui.pip.findActivity

/** Uses the app's configured support channel for video reports. */
fun openVideoReportEmail(context: Context) {
    val email = BuildConfig.FEEDBACK_EMAIL
    if (email.isBlank()) {
        Toast.makeText(context, R.string.feedback_unavailable, Toast.LENGTH_SHORT).show()
        return
    }
    val subject = "${BuildConfig.APP_NAME} Video Report"
    val uri = Uri.parse("mailto:${Uri.encode(email, "@._+-")}?subject=${Uri.encode(subject)}")
    val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
        putExtra(Intent.EXTRA_EMAIL, arrayOf(email))
        putExtra(Intent.EXTRA_SUBJECT, subject)
    }
    if (intent.resolveActivity(context.packageManager) == null) {
        Toast.makeText(context, R.string.feedback_unavailable, Toast.LENGTH_SHORT).show()
        return
    }
    val chooser = Intent.createChooser(intent, context.getString(R.string.more_report)).apply {
        if (context.findActivity() == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(chooser) }.onFailure {
        Toast.makeText(context, R.string.feedback_unavailable, Toast.LENGTH_SHORT).show()
    }
}
