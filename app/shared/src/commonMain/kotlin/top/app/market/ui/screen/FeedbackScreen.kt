package top.app.market.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.jetbrains.compose.resources.stringResource
import top.app.market.domain.repository.FeedbackType
import top.app.market.resources.Res
import top.app.market.resources.feedback
import top.app.market.resources.feedback_contact
import top.app.market.resources.feedback_content
import top.app.market.resources.feedback_device_info
import top.app.market.resources.feedback_send_via_email
import top.app.market.resources.feedback_submit
import top.app.market.resources.feedback_success
import top.app.market.resources.feedback_type
import top.app.market.resources.feedback_type_bug
import top.app.market.resources.feedback_type_other
import top.app.market.resources.feedback_type_suggestion
import top.app.market.ui.component.AppButton
import top.app.market.ui.component.AppButtonText
import top.app.market.ui.component.MarketScaffold
import top.app.market.ui.component.PageVerticalPadding
import top.app.market.viewmodel.FeedbackViewModel
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import androidx.compose.foundation.lazy.LazyColumn

@Composable
fun FeedbackScreen(
    viewModel: FeedbackViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    MarketScaffold(
        title = stringResource(Res.string.feedback),
        onBack = onBack
    ) { innerPadding, backdropModifier, scrollBehavior ->
        val layoutDirection = LocalLayoutDirection.current
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .then(backdropModifier)
                .scrollEndHaptic()
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(
                start = innerPadding.calculateStartPadding(layoutDirection) + 12.dp,
                end = innerPadding.calculateEndPadding(layoutDirection) + 12.dp,
                top = innerPadding.calculateTopPadding() + PageVerticalPadding,
                bottom = innerPadding.calculateBottomPadding() + PageVerticalPadding,
            ),
        ) {
            if (state.submitted) {
                item(key = "success") {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = stringResource(Res.string.feedback_success),
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            } else {
                item(key = "type") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(Res.string.feedback_type),
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FeedbackType.entries.forEach { type ->
                                val label = when (type) {
                                    FeedbackType.BUG -> stringResource(Res.string.feedback_type_bug)
                                    FeedbackType.SUGGESTION -> stringResource(Res.string.feedback_type_suggestion)
                                    FeedbackType.OTHER -> stringResource(Res.string.feedback_type_other)
                                }
                                val selected = state.type == type
                                AppButton(
                                    onClick = { viewModel.setType(type) },
                                    enabled = !state.submitting,
                                    colors = if (selected) {
                                        ButtonDefaults.buttonColorsPrimary()
                                    } else {
                                        ButtonDefaults.buttonColors()
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    AppButtonText(label)
                                }
                            }
                        }
                    }
                }

                item(key = "content") {
                    TextField(
                        value = state.content,
                        onValueChange = viewModel::setContent,
                        label = stringResource(Res.string.feedback_content),
                        singleLine = false,
                        minLines = 6,
                        maxLines = 12,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                item(key = "contact") {
                    TextField(
                        value = state.contact,
                        onValueChange = viewModel::setContact,
                        label = stringResource(Res.string.feedback_contact),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                item(key = "device") {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = stringResource(Res.string.feedback_device_info),
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                            Text(
                                text = "Yousj Market ${viewModel.appVersion} · ${viewModel.deviceInfo}",
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }

                if (state.errorMessage.isNotBlank()) {
                    item(key = "error") {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = state.errorMessage,
                                color = MiuixTheme.colorScheme.error,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                }

                item(key = "submit") {
                    AppButton(
                        onClick = viewModel::submit,
                        enabled = !state.submitting,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (state.submitting) {
                            InfiniteProgressIndicator(color = MiuixTheme.colorScheme.onPrimary, size = 18.dp)
                        } else {
                            AppButtonText(stringResource(Res.string.feedback_submit))
                        }
                    }
                }

                if (state.showEmailFallback) {
                    item(key = "email_fallback") {
                        AppButton(
                            onClick = viewModel::sendViaEmail,
                            enabled = !state.submitting,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            AppButtonText(stringResource(Res.string.feedback_send_via_email))
                        }
                    }
                }
            }
        }
    }
}
