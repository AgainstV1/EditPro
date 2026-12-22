package com.editpro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Bg = Color(0xFF0D0E10)
private val Panel = Color(0xFF16181B)
private val Line = Color(0xFF2A2D31)
private val TextMain = Color(0xFFEDEDED)
private val TextDim = Color(0xFF8A8F96)
private val Accent = Color(0xFF3B82F6)

@Composable
fun HomeScreen(
    projects: List<String>,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    onDelete: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Bg)
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("EditPro", color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Box(Modifier.weight(1f))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Accent)
                    .clickable(onClick = onNew)
                    .padding(horizontal = 16.dp, vertical = 9.dp)
            ) {
                Text("New project", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }

        if (projects.isEmpty()) {
            Text("No projects yet.", color = TextDim, fontSize = 12.sp)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(remember(projects) { projects }) { name ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Panel)
                            .clickable { onOpen(name) }
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Text(name, color = TextMain, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Text(
                            "Delete",
                            color = TextDim,
                            fontSize = 11.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onDelete(name) }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}
