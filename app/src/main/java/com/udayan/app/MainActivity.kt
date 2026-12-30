package com.udayan.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

data class Member(
    val name: String
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            MaterialTheme {
                var name by remember { mutableStateOf("") }
                val members = remember {
                    mutableStateListOf<Member>()
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                ) {
                    Text(
                        "উদয়ন",
                        style = MaterialTheme.typography.headlineLarge
                    )

                    Text("সদস্য ব্যবস্থাপনা")

                    Spacer(Modifier.height(20.dp))

                    Card(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Text("মোট সদস্য: ${members.size} জন")
                            Text("মাসিক লক্ষ্য: ${members.size * 5000} টাকা")
                            Text("১০ জনের পূর্ণ লক্ষ্য: ৫০,০০০ টাকা")
                        }
                    }

                    Spacer(Modifier.height(20.dp))

                    Text(
                        "নতুন সদস্য যোগ করুন",
                        style = MaterialTheme.typography.titleMedium
                    )

                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("সদস্যের নাম") },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Button(
                        onClick = {
                            if (name.isNotBlank() && members.size < 10) {
                                members.add(Member(name.trim()))
                                name = ""
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = name.isNotBlank() && members.size < 10
                    ) {
                        Text("সদস্য যোগ করুন")
                    }

                    Spacer(Modifier.height(16.dp))

                    Text(
                        "সদস্য তালিকা",
                        style = MaterialTheme.typography.titleLarge
                    )

                    LazyColumn {
                        items(members) { member ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    horizontalArrangement =
                                        Arrangement.SpaceBetween
                                ) {
                                    Text(member.name)
                                    Text("৳৫,০০০")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
