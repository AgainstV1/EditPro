package com.editpro.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.editpro.effects.EffectLibrary

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val loaded = EffectLibrary.load(this)
        setContent {
            Column(
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0D0E10))
                    .padding(24.dp)
            ) {
                Text("Effects", color = Color(0xFFEDEDED), fontSize = 15.sp)
                LazyColumn {
                    items(remember { loaded.effects }) { effect ->
                        Text(
                            "${effect.name}   ${effect.kind.name.lowercase()}",
                            color = Color(0xFF9A9A9A),
                            fontSize = 12.sp
                        )
                    }
                }
                loaded.errors.forEach { error ->
                    Text(error, color = Color(0xFFFF6B6B), fontSize = 11.sp)
                }
            }
        }
    }
}
