package com.danilkinkin.buckwheat.keyboard

import android.util.Log
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.*
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.danilkinkin.buckwheat.R
import com.danilkinkin.buckwheat.data.AppViewModel
import com.danilkinkin.buckwheat.data.SpendsViewModel
import com.danilkinkin.buckwheat.data.entities.Transaction
import com.danilkinkin.buckwheat.data.entities.TransactionType
import com.danilkinkin.buckwheat.di.TUTORS
import com.danilkinkin.buckwheat.editor.EditMode
import com.danilkinkin.buckwheat.editor.EditStage
import com.danilkinkin.buckwheat.editor.EditorViewModel
import com.danilkinkin.buckwheat.ui.BuckwheatTheme
import com.danilkinkin.buckwheat.util.getFloatDivider
import com.danilkinkin.buckwheat.util.join
import com.danilkinkin.buckwheat.util.tryConvertStringToNumber
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import com.danilkinkin.buckwheat.util.isSameDay
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Date

val BUTTON_GAP = 6.dp

private data class SavingsPrompt(
    val amount: BigDecimal,
    val leftToday: BigDecimal,
    val savingsLeft: BigDecimal,
    val overflow: BigDecimal,
)

private fun BigDecimal.toMoney(): String =
    setScale(2, RoundingMode.HALF_EVEN).stripTrailingZeros().toPlainString()

enum class KeyboardAction { PUT_NUMBER, SET_DOT, REMOVE_LAST }

@Composable
fun Keyboard(
    modifier: Modifier = Modifier,
    spendsViewModel: SpendsViewModel = hiltViewModel(),
    appViewModel: AppViewModel = hiltViewModel(),
    editorViewModel: EditorViewModel = hiltViewModel(),
) {
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val mode by editorViewModel.mode.observeAsState(EditMode.ADD)
    val currentRawSpent by editorViewModel.rawSpentValue.observeAsState("")
    val manualTreat by editorViewModel.manualTreat.observeAsState(false)
    var showTreatWarning by remember { mutableStateOf(false) }
    var treatWarningDismissed by remember(mode, editorViewModel.editedTransaction) {
        mutableStateOf(false)
    }

    LaunchedEffect(currentRawSpent, editorViewModel.currentDate, manualTreat, mode) {
        val amount = currentRawSpent.toBigDecimalOrNull() ?: java.math.BigDecimal.ZERO
        val exceeds = spendsViewModel.exceedsTreatThreshold(
            amount,
            editorViewModel.currentDate,
            editorViewModel.editedTransaction?.uid ?: 0,
        )
        if (!exceeds) treatWarningDismissed = false
        showTreatWarning = exceeds && !manualTreat && !treatWarningDismissed
    }

    if (showTreatWarning) {
        AlertDialog(
            onDismissRequest = {
                showTreatWarning = false
                treatWarningDismissed = true
            },
            title = { Text(stringResource(R.string.treat_popup_title)) },
            text = { Text(stringResource(R.string.treat_popup_message)) },
            confirmButton = {
                TextButton(onClick = {
                    editorViewModel.manualTreat.value = true
                    showTreatWarning = false
                    treatWarningDismissed = true
                }) { Text(stringResource(R.string.treat_popup_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showTreatWarning = false
                    treatWarningDismissed = true
                }) { Text(stringResource(R.string.treat_popup_dismiss)) }
            },
        )
    }

    val dailyBudget by spendsViewModel.dailyBudget.observeAsState(BigDecimal.ZERO)
    val spentFromDailyBudget by spendsViewModel.spentFromDailyBudget.observeAsState(BigDecimal.ZERO)
    val savingsPool by spendsViewModel.savingsPool.observeAsState(BigDecimal.ZERO)
    val savingsSpent by spendsViewModel.savingsSpent.observeAsState(BigDecimal.ZERO)
    var savingsPrompt by remember { mutableStateOf<SavingsPrompt?>(null) }

    // Saves the spend being edited; `savingsPortion` of it is paid from the savings pool
    val commitSpend: (BigDecimal) -> Unit = { savingsPortion ->
        runBlocking {
            if (editorViewModel.canCommitEditingSpent()) {
                if (mode == EditMode.EDIT) {
                    val newVersionOfSpent =
                        editorViewModel.editedTransaction!!.copy(
                            value = editorViewModel.currentSpent,
                            date = editorViewModel.currentDate,
                            manualTreat = editorViewModel.manualTreat.value ?: false,
                            automaticTreat = false,
                            comment = (editorViewModel.currentComment.value
                                ?: "").trim(),
                            savingsPortion = savingsPortion,
                        ).apply {
                            // copy() doesn't carry uid (declared in the body).
                            // Keep it, so details imported from a slip stay linked
                            uid = editorViewModel.editedTransaction!!.uid
                        }

                    spendsViewModel.removeSpent(
                        editorViewModel.editedTransaction!!,
                        silent = true
                    )
                    spendsViewModel.addSpent(newVersionOfSpent)
                } else {
                    spendsViewModel.addSpent(
                        Transaction(
                            type = TransactionType.SPENT,
                            value = editorViewModel.currentSpent,
                            date = Date(),
                            manualTreat = editorViewModel.manualTreat.value ?: false,
                            automaticTreat = false,
                            comment = (editorViewModel.currentComment.value
                                ?: "").trim(),
                            savingsPortion = savingsPortion,
                        )
                    )
                    appViewModel.activateTutorial(TUTORS.OPEN_HISTORY)
                }

                editorViewModel.resetEditingSpent()
            }
        }
    }

    savingsPrompt?.let { prompt ->
        val payable = prompt.amount.coerceAtMost(prompt.savingsLeft)
        val overflowFromSavings = prompt.overflow.coerceAtMost(prompt.savingsLeft)

        AlertDialog(
            onDismissRequest = { savingsPrompt = null },
            title = { Text(stringResource(R.string.savings_prompt_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.savings_prompt_message,
                        prompt.amount.toMoney(),
                        prompt.leftToday.coerceAtLeast(BigDecimal.ZERO).toMoney(),
                        prompt.savingsLeft.toMoney(),
                    )
                )
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = {
                        savingsPrompt = null
                        commitSpend(overflowFromSavings)
                    }) {
                        Text(stringResource(R.string.savings_prompt_overflow, overflowFromSavings.toMoney()))
                    }
                    if (payable > overflowFromSavings) {
                        TextButton(onClick = {
                            savingsPrompt = null
                            commitSpend(payable)
                        }) {
                            Text(stringResource(R.string.savings_prompt_all, payable.toMoney()))
                        }
                    }
                    TextButton(onClick = {
                        savingsPrompt = null
                        commitSpend(BigDecimal.ZERO)
                    }) { Text(stringResource(R.string.savings_prompt_keep)) }
                }
            },
        )
    }

    var debugProgress by remember { mutableStateOf(0) }
    val dispatch = rememberAppKeyboardDispatcher { action, value ->
        var isMutate = true
        var newValue = editorViewModel.rawSpentValue.value ?: ""

        when (action) {
            KeyboardAction.PUT_NUMBER -> {
                newValue += value
            }

            KeyboardAction.SET_DOT -> {
                newValue += "."
            }

            KeyboardAction.REMOVE_LAST -> {
                newValue = newValue.dropLast(1)
                Log.d("mode", mode.toString())
                Log.d("newValue", "'${newValue}'")

                if (newValue == "") {
                    if (mode === EditMode.ADD) runBlocking {
                        editorViewModel.resetEditingSpent()

                        isMutate = false
                    }
                }
            }
        }

        if (isMutate) runBlocking {
            editorViewModel.rawSpentValue.value =
                tryConvertStringToNumber(newValue).join(third = false)

            if (editorViewModel.stage.value === EditStage.IDLE) editorViewModel.startCreatingSpent()
            editorViewModel.modifyEditingSpent(editorViewModel.rawSpentValue.value!!.toBigDecimal())
        } else if (newValue == "") {
            editorViewModel.rawSpentValue.value = newValue
        }
    }

    Column(
        modifier
            .fillMaxSize()
            .padding(14.dp)
    ) {
        Row(
            Modifier
                .fillMaxSize()
                .weight(1F)
        ) {
            for (i in 7..9) {
                KeyboardButton(
                    modifier = Modifier
                        .weight(1F)
                        .padding(BUTTON_GAP),
                    type = KeyboardButtonType.DEFAULT,
                    text = i.toString(),
                    onClick = {
                        dispatch(KeyboardAction.PUT_NUMBER, i)
                        debugProgress = 0
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                )
            }
            KeyboardButton(
                modifier = Modifier
                    .weight(1F)
                    .padding(BUTTON_GAP),
                type = KeyboardButtonType.SECONDARY,
                icon = painterResource(R.drawable.ic_backspace),
                onClick = {
                    dispatch(KeyboardAction.REMOVE_LAST, null)
                    debugProgress = 0
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                },
                onLongClick = {
                    debugProgress = 0
                    if (mode === EditMode.ADD) {
                        editorViewModel.resetEditingSpent()
                    } else {
                        editorViewModel.rawSpentValue.value =
                            tryConvertStringToNumber("0").join(third = false)

                        if (editorViewModel.stage.value === EditStage.IDLE) editorViewModel.startCreatingSpent()
                        editorViewModel.modifyEditingSpent(editorViewModel.rawSpentValue.value!!.toBigDecimal())
                    }
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                },
            )
        }
        Row(
            Modifier
                .fillMaxSize()
                .weight(3F)
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .weight(3F)
            ) {
                Row(
                    Modifier
                        .fillMaxSize()
                        .weight(1F)
                ) {
                    for (i in 4..6) {
                        KeyboardButton(
                            modifier = Modifier
                                .weight(1F)
                                .padding(BUTTON_GAP),
                            type = KeyboardButtonType.DEFAULT,
                            text = i.toString(),
                            onClick = {
                                dispatch(KeyboardAction.PUT_NUMBER, i)
                                debugProgress = 0
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        )
                    }
                }
                Row(
                    Modifier
                        .fillMaxSize()
                        .weight(1F)
                ) {
                    for (i in 1..3) {
                        KeyboardButton(
                            modifier = Modifier
                                .weight(1F)
                                .padding(BUTTON_GAP),
                            type = KeyboardButtonType.DEFAULT,
                            text = i.toString(),
                            onClick = {
                                dispatch(KeyboardAction.PUT_NUMBER, i)
                                debugProgress = 0
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        )
                    }
                }
                Row(
                    Modifier
                        .fillMaxSize()
                        .weight(1F)
                ) {
                    KeyboardButton(
                        modifier = Modifier
                            .weight(2F)
                            .padding(BUTTON_GAP),
                        type = KeyboardButtonType.DEFAULT,
                        text = "0",
                        onClick = {
                            dispatch(KeyboardAction.PUT_NUMBER, 0)
                            debugProgress += 1
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        },
                    )
                    KeyboardButton(
                        modifier = Modifier
                            .weight(1F)
                            .padding(BUTTON_GAP),
                        type = KeyboardButtonType.DEFAULT,
                        text = getFloatDivider(),
                        onClick = {
                            dispatch(KeyboardAction.SET_DOT, null)
                            debugProgress = if (debugProgress == 8) -1 else 0
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    )
                }
            }
            Column(
                Modifier
                    .fillMaxSize()
                    .weight(1F)
            ) {
                val fixedSpent = tryConvertStringToNumber(currentRawSpent).join(third = false)

                AnimatedContent(
                    label = "Delete or Apply",
                    targetState = (fixedSpent == "0" || fixedSpent == "0." || fixedSpent == "0.0") && mode === EditMode.EDIT,
                    transitionSpec = {
                        if (targetState && !initialState) {
                            fadeIn(
                                tween(durationMillis = 250)
                            ) togetherWith fadeOut(
                                tween(durationMillis = 250)
                            )
                        } else {
                            fadeIn(
                                tween(durationMillis = 250)
                            ) togetherWith fadeOut(
                                tween(durationMillis = 250)
                            )
                        }.using(
                            SizeTransform(clip = false)
                        )
                    }
                ) { targetIsDelete ->
                    if (targetIsDelete) {
                        KeyboardButton(
                            modifier = Modifier
                                .weight(1F)
                                .padding(BUTTON_GAP),
                            type = KeyboardButtonType.DELETE,
                            icon = painterResource(R.drawable.ic_delete_forever),
                            onClick = {
                                editorViewModel.editedTransaction?.let {
                                    spendsViewModel.removeSpent(
                                        it
                                    )
                                }
                                editorViewModel.resetEditingSpent()
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                        )
                    } else {
                        KeyboardButton(
                            modifier = Modifier
                                .weight(1F)
                                .padding(BUTTON_GAP),
                            type = KeyboardButtonType.PRIMARY,
                            icon = painterResource(R.drawable.ic_apply),
                            onClick = {
                                if (debugProgress == -1) {
                                    editorViewModel.resetEditingSpent()

                                    appViewModel.setIsDebug(!appViewModel.isDebug.value!!)

                                    coroutineScope.launch {
                                        appViewModel.showSnackbar(
                                            "Debug ${
                                                if (appViewModel.isDebug.value!!) {
                                                    "ON"
                                                } else {
                                                    "OFF"
                                                }
                                            }"
                                        )
                                    }

                                    return@KeyboardButton
                                }

                                debugProgress = 0

                                if (editorViewModel.canCommitEditingSpent()) {
                                    val amount = editorViewModel.currentSpent
                                    val edited = editorViewModel.editedTransaction
                                    val isEdit = mode == EditMode.EDIT && edited != null
                                    val isToday = isSameDay(editorViewModel.currentDate, Date())
                                    val keepSame = isEdit && amount.compareTo(edited!!.value) == 0

                                    // Money this payment already holds in the daily budget / savings,
                                    // so editing it doesn't count it twice
                                    val ownDaily = if (isEdit && isSameDay(edited!!.date, Date())) {
                                        edited.dailyPortion
                                    } else {
                                        BigDecimal.ZERO
                                    }
                                    val ownSavings = if (isEdit) edited!!.savingsPortion else BigDecimal.ZERO
                                    val leftToday = dailyBudget - (spentFromDailyBudget - ownDaily)
                                    val savingsLeft = savingsPool - (savingsSpent - ownSavings)
                                    val overflow = amount - leftToday.coerceAtLeast(BigDecimal.ZERO)

                                    when {
                                        keepSame -> commitSpend(edited!!.savingsPortion)
                                        savingsPool > BigDecimal.ZERO && isToday
                                                && overflow > BigDecimal.ZERO
                                                && savingsLeft > BigDecimal.ZERO -> {
                                            savingsPrompt = SavingsPrompt(
                                                amount = amount,
                                                leftToday = leftToday,
                                                savingsLeft = savingsLeft,
                                                overflow = overflow,
                                            )
                                        }
                                        isEdit && !isToday -> commitSpend(
                                            edited!!.savingsPortion.coerceAtMost(amount)
                                        )
                                        else -> commitSpend(BigDecimal.ZERO)
                                    }
                                }
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Preview
@Composable
fun KeyboardPreview() {
    BuckwheatTheme {
        Keyboard()
    }
}
