package com.mohamedmontaser.splitease

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.mohamedmontaser.splitease.data.SplitEaseDatabase
import com.mohamedmontaser.splitease.data.SplitEaseRepository
import com.mohamedmontaser.splitease.ui.SplitEaseViewModel
import com.mohamedmontaser.splitease.ui.SplitEaseApp
import com.mohamedmontaser.splitease.ui.theme.SplitEaseTheme

class MainActivity : ComponentActivity() {

    private val repository: SplitEaseRepository by lazy {
        val db = SplitEaseDatabase.getInstance(applicationContext)
        SplitEaseRepository(db.groupDao(), db.personDao(), db.expenseDao())
    }

    private val viewModel: SplitEaseViewModel by viewModels {
        SplitEaseViewModel.factory(repository)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SplitEaseTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    SplitEaseApp(viewModel = viewModel)
                }
            }
        }
    }
}
