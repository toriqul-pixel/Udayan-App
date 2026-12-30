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

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("udayan_members", MODE_PRIVATE)

        val defaultMembers = listOf(
            "Ashraful Islam",
            "Imran Mahmud",
            "Khairul Bashar",
            "Rashed Shekh",
            "Shariful Islam-1 Brimagura",
            "Shariful Mridha-2 Jamalpur",
            "A. Rahman",
            "Toriqul Islam",
            "Mubin Molla",
            "Babu Kazi"
        )

        if (!prefs.getBoolean("members_initialized", false)) {
            prefs.edit()
                .putStringSet("members", defaultMembers.toSet())
                .putBoolean("members_initialized", true)
                .apply()
        }

        setContent {
            MaterialTheme {
                val members = remember {
                    mutableStateListOf<String>().apply {
                        addAll(
                            prefs.getStringSet("members", emptySet())
                                ?.toList()
                                ?.sortedBy {
                                    val index = defaultMembers.indexOf(it)
                                    if (index < 0) 999 else index
                                } ?: emptyList()
                        )
                    }
                }

                var name by remember { mutableStateOf("") }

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
                            val newName = name.trim()

                            if (
                                newName.isNotEmpty() &&
                                members.size < 10 &&
                                members.none {
                                    it.equals(newName, ignoreCase = true)
                                }
                            ) {
                                members.add(newName)

                                prefs.edit()
                                    .putStringSet(
                                        "members",
                                        members.toSet()
                                    )
                                    .apply()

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
                                    Text(member)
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
