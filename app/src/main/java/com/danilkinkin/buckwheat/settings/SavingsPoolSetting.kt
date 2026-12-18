package com.danilkinkin.buckwheat.settings

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import com.danilkinkin.buckwheat.R
import com.danilkinkin.buckwheat.base.ButtonRow
import com.danilkinkin.buckwheat.data.SpendsViewModel
import java.math.BigDecimal

@Composable
fun SavingsPoolSetting(spendsViewModel: SpendsViewModel = hiltViewModel()) {
    val pool by spendsViewModel.savingsPool.observeAsState(BigDecimal.ZERO)
    var editing by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }

    ButtonRow(
        icon = painterResource(R.drawable.ic_balance_wallet),
        text = stringResource(R.string.savings_pool_label),
        description = stringResource(R.string.savings_pool_description),
        endCaption = if (pool > BigDecimal.ZERO) {
            pool.stripTrailingZeros().toPlainString()
        } else {
            stringResource(R.string.savings_pool_off)
        },
        onClick = {
            input = if (pool > BigDecimal.ZERO) pool.stripTrailingZeros().toPlainString() else ""
            editing = true
        },
    )

    if (editing) {
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(stringResource(R.string.savings_pool_label)) },
            text = {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    supportingText = { Text(stringResource(R.string.savings_pool_hint)) },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    spendsViewModel.setSavingsPool(input.replace(',', '.').toBigDecimalOrNull() ?: BigDecimal.ZERO)
                    editing = false
                }) { Text(stringResource(R.string.savings_pool_save)) }
            },
            dismissButton = {
                TextButton(onClick = { editing = false }) {
                    Text(stringResource(R.string.savings_pool_cancel))
                }
            },
        )
    }
}
