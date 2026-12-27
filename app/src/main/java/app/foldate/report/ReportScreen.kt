// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.report

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.foldate.AppContainer
import app.foldate.ui.FoldIcons
import app.foldate.ui.PageColumn
import app.foldate.ui.Section
import app.foldate.ui.SectionBody
import app.foldate.ui.Steps

/** Report a problem: what would help to find it, shown in full before it goes anywhere, and only by the user's hand. */
@Composable
fun ReportScreen(container: AppContainer, repo: String, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val context = LocalContext.current
    val report = remember { ProblemReport.make(context, container) }
    var copied by remember { mutableStateOf(false) }
    fun copy() {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Foldate report", report))
        copied = true
    }
    fun open(intent: Intent) = runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

    PageColumn {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            IconButton(onClick = onClose) { Icon(FoldIcons.Back, "Back") }
            Text("Report a problem", style = MaterialTheme.typography.headlineMedium)
        }
        Section(footer = "Foldate sends nothing by itself. GitHub is public, and posting there needs an account. Share works with any app, such as email or Reddit.") {
            SectionBody {
                Steps(
                    "Make the problem happen once more, if you can, then come straight back here.",
                    "Look through the report below. It's about your phone and Foldate's settings, and leaves out your apps, messages and pictures.",
                    "Copy it, and paste it where the form asks for the report. Say what you did and what you saw.",
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button(
                        onClick = {
                            copy()
                            open(Intent(Intent.ACTION_VIEW, "$repo/issues/new?template=bug_report.yml".toUri()))
                        },
                    ) { Text("Copy and open GitHub") }
                    FilledTonalButton(onClick = {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "Foldate report").putExtra(Intent.EXTRA_TEXT, report)
                        open(Intent.createChooser(send, null))
                    }) { Text("Share") }
                    FilledTonalButton(onClick = { copy() }) { Text(if (copied) "Copied" else "Copy") }
                }
            }
        }
        Section(title = "The report") {
            SelectionContainer {
                Text(report, Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            }
        }
    }
}
