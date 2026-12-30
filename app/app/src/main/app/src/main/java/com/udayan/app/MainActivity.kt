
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

data class Member(val name: String, val deposit: Int = 0)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                UdayanApp()
            }
        }
    }
}

@Composable
fun UdayanApp() {
    val members = remember {
        mutableStateListOf(
            Member("সদস্য ১"), Member("সদস্য ২"),
            Member("সদস্য ৩"), Member("সদস্য ৪"),
            Member("সদস্য ৫"), Member("সদস্য ৬"),
            Member("সদস্য ৭"), Member("সদস্য ৮"),
            Member("সদস্য ৯"), Member("সদস্য ১০")
        )
    }

    var expense by remember { mutableIntStateOf(0) }
    var amount by remember { mutableStateOf("") }

    val total = members.sumOf { it.deposit }

    Scaffold { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text("উদয়ন", style = MaterialTheme.typography.headlineLarge)
                Text("মোট জমা: ৳$total")
                Text("মোট খরচ: ৳$expense")
                Text("বর্তমান অবশিষ্ট: ৳${total - expense}")
                Divider()
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it },
                    label = { Text("খরচের পরিমাণ") }
                )
                Button(onClick = {
                    amount.toIntOrNull()?.let {
                        expense += it
                        amount = ""
                    }
                }) {
                    Text("খরচ যোগ করুন")
                }
                Divider()
                Text("সদস্যদের জমা", style = MaterialTheme.typography.titleLarge)
            }

            items(members.indices.toList()) { index ->
                Column {
                    Text(members[index].name)
                    Text("জমা: ৳${members[index].deposit}")
                    Button(onClick = {
                        members[index] = members[index].copy(
                            deposit = members[index].deposit + 5000
                        )
                    }) {
                        Text("৳৫,০০০ জমা যোগ করুন")
                    }
                    Divider()
                }
            }
        }
    }
}
