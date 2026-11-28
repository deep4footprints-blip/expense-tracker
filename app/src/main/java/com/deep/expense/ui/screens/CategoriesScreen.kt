package com.deep.expense.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.deep.expense.Store
import com.deep.expense.core.ledger.Categories
import com.deep.expense.core.ledger.Category
import com.deep.expense.ui.*

/** Your categories: add, rename, re-icon or delete. Built-in ones are listed for reference. */
@Composable
fun CategoriesScreen(onBack: () -> Unit) {
    CategoryVersion.v
    var edit by remember { mutableStateOf<Category?>(null) }
    var adding by remember { mutableStateOf<Boolean?>(null) }   // true = income, false = spend
    var confirmDelete by remember { mutableStateOf<Category?>(null) }
    Screen("Categories", onBack, actions = { IconButton(onClick = { adding = false }) { Icon(Icons.Default.Add, "New category") } }) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { adding = false }) { Text("New spend category") }
                OutlinedButton(onClick = { adding = true }) { Text("New income type") }
            }
            Label("Yours")
            if (Categories.custom.isEmpty()) Muted("None yet. Add things like Pet care, Kid's school, Bike EMI or Side business.")
        }
        Categories.custom.forEach { c ->
            item(key = c.id) {
                Row(Modifier.fillMaxWidth().clickable { edit = c }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CatIcon(c.id, 40.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) { Text(c.name); Muted(c.group) }
                    TextButton(onClick = { confirmDelete = c }) { Text("Delete", color = Palette.up) }
                }
            }
        }
        Categories.all.filter { !it.custom && it.group != "Flows" }.groupBy { it.group }.forEach { (g, list) ->
            item(key = "g$g") {
                Label(if (g == Categories.ONE_TIME_GROUP) "One-time big purchases" else g)
                list.forEach { c ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        CatIcon(c.id, 32.dp); Spacer(Modifier.width(12.dp)); Text(c.name)
                    }
                }
            }
        }
    }
    adding?.let { inc -> CategoryEditDialog(null, inc, onDismiss = { adding = null }) { adding = null } }
    edit?.let { c -> CategoryEditDialog(c, c.group == "Income", onDismiss = { edit = null }) { edit = null; Store.repo.scheduleRecompute(100) } }
    confirmDelete?.let { c ->
        AlertDialog(onDismissRequest = { confirmDelete = null }, title = { Text("Delete ${c.name}?") },
            text = { Muted("Transactions in it become Uncategorised. Rules that set it stop working.") },
            confirmButton = { TextButton(onClick = { Store.repo.deleteCategory(c.id); confirmDelete = null }) { Text("Delete", color = Palette.up) } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } })
    }
}
