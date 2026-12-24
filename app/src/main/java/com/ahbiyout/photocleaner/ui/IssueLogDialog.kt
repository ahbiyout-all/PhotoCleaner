package com.ahbiyout.photocleaner.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.ahbiyout.photocleaner.data.IssueRecord
import com.ahbiyout.photocleaner.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun formatIssueTime(time: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(time))

internal fun formatIssueReport(context: Context, records: List<IssueRecord>): String = formatIssueReport(
    records = records,
    title = context.getString(R.string.issue_report_title),
    summary = context.getString(R.string.issue_report_summary, records.size),
    empty = context.getString(R.string.issue_report_empty)
)

internal fun formatIssueReport(
    records: List<IssueRecord>,
    title: String,
    summary: String,
    empty: String
): String = buildString {
    appendLine(title)
    appendLine(summary)
    appendLine()
    if (records.isEmpty()) {
        appendLine(empty)
    } else {
        records.forEach { record ->
            appendLine("- ${formatIssueTime(record.time)} [${record.scope}] ${record.detail}")
        }
    }
}

/** 기기에만 저장된 최근 오류를 보여주고, 사용자가 직접 공유하거나 비울 수 있게 합니다. */
@Composable
internal fun IssueLogDialog(
    state: PhotoViewModel.UiState,
    ui: PhotoScreenState,
    vm: PhotoViewModel,
    context: Context
) {
    val records = state.issueLog
    AlertDialog(
        onDismissRequest = { ui.showIssues = false },
        title = { Text(stringResource(R.string.title_issue_log)) },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Text(
                        stringResource(R.string.issue_log_storage_hint, records.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (records.isEmpty()) {
                    item { Text(stringResource(R.string.issue_log_empty), style = MaterialTheme.typography.bodySmall) }
                }
                items(records) { record ->
                    Column {
                        Text(
                            stringResource(R.string.issue_log_record_meta, formatIssueTime(record.time), record.scope),
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(record.detail, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { ui.showIssues = false }) { Text(stringResource(R.string.action_close)) }
        },
        dismissButton = {
            Row {
                TextButton(
                    onClick = { vm.clearIssueLog(); ui.showIssues = false },
                    enabled = records.isNotEmpty()
                ) { Text(stringResource(R.string.action_clear_issue_log)) }
                TextButton(
                    onClick = {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.issue_report_title))
                            putExtra(Intent.EXTRA_TEXT, formatIssueReport(context, records))
                        }
                        context.startActivity(Intent.createChooser(intent, context.getString(R.string.issue_log_share_chooser)))
                    },
                    enabled = records.isNotEmpty()
                ) { Text(stringResource(R.string.action_share)) }
            }
        }
    )
}
