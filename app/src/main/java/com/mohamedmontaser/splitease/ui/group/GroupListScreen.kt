package com.mohamedmontaser.splitease.ui.group

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mohamedmontaser.splitease.data.GroupEntity

@Composable
fun GroupListScreen(
    groups: List<GroupEntity>,
    onCreateGroup: (String) -> Unit,
    onOpenGroup: (Long) -> Unit
) {
    var newGroupName by remember { mutableStateOf("") }

    Scaffold(topBar = { TopAppBar(title = { Text("SplitEase") }) }) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = newGroupName,
                    onValueChange = { newGroupName = it },
                    label = { Text("New group name") },
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = {
                    onCreateGroup(newGroupName)
                    newGroupName = ""
                }) {
                    Text("Create")
                }
            }

            LazyColumn(modifier = Modifier.padding(top = 16.dp)) {
                items(groups, key = { it.id }) { group ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        onClick = { onOpenGroup(group.id) }
                    ) {
                        Text(text = group.name, modifier = Modifier.padding(16.dp))
                    }
                }
            }
        }
    }
}
