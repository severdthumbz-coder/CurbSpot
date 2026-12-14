package com.curbspot.app.ui.vehicle

import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.SharingStarted
import com.curbspot.app.ui.components.picture
import com.curbspot.app.domain.repository.SettingsRepository
import com.curbspot.app.domain.model.VehicleType
import com.curbspot.app.R
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.Alignment
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.curbspot.app.domain.logic.Vin
import com.curbspot.app.domain.model.Vehicle
import com.curbspot.app.domain.repository.VehicleRepository
import com.curbspot.app.ui.components.ScreenBar
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class VehicleForm(
    val vin: String = "",
    val make: String = "",
    val model: String = "",
    val year: String = "",
    val color: String = "",
    val plate: String = "",
    val plateRegion: String = "",
    val vinError: String? = null,
    val yearError: String? = null,
    val message: String? = null,
)

@HiltViewModel
class VehicleViewModel @Inject constructor(
    private val repository: VehicleRepository,
    private val settings: SettingsRepository,
) : ViewModel() {

    val mapPicture = settings.settings.map { it.vehicleType }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun choosePicture(type: VehicleType?) {
        viewModelScope.launch { settings.setVehicleType(type) }
    }

    private val _form = MutableStateFlow(VehicleForm())
    val form = _form.asStateFlow()

    init {
        viewModelScope.launch {
            val saved = repository.vehicle.first() ?: return@launch
            _form.value = VehicleForm(
                saved.vin, saved.make, saved.model, saved.year?.toString().orEmpty(),
                saved.color, saved.plate, saved.plateRegion,
            )
        }
    }

    fun edit(change: (VehicleForm) -> VehicleForm) =
        _form.update { change(it).copy(vinError = null, yearError = null, message = null) }

    fun save() {
        val form = _form.value
        val vinError = Vin.error(form.vin)
        val year = form.year.trim().toIntOrNull()
        val yearError = if (form.year.isNotBlank() && (year == null || year !in 1900..2100)) {
            "Enter a four-digit year"
        } else {
            null
        }
        if (vinError != null || yearError != null) {
            _form.update { it.copy(vinError = vinError, yearError = yearError) }
            return
        }
        viewModelScope.launch {
            val vin = Vin.normalize(form.vin)
            repository.save(
                Vehicle(
                    vin, form.make.trim(), form.model.trim(), year, form.color.trim(),
                    form.plate.trim().uppercase(), form.plateRegion.trim().uppercase(),
                ),
            )
            _form.update { it.copy(vin = vin, message = "Vehicle saved") }
        }
    }

    fun remove() {
        viewModelScope.launch {
            repository.clear()
            _form.value = VehicleForm(message = "Vehicle removed")
        }
    }
}

private val Words = KeyboardOptions(capitalization = KeyboardCapitalization.Words)
private val Capitals = KeyboardOptions(
    capitalization = KeyboardCapitalization.Characters,
    autoCorrectEnabled = false,
)

@Composable
private fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    keyboard: KeyboardOptions = Words,
    error: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        keyboardOptions = keyboard,
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MapPicturePicker(selected: VehicleType?, onSelect: (VehicleType?) -> Unit) {
    Text("Picture on the map", style = MaterialTheme.typography.titleMedium)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        (listOf<VehicleType?>(null) + VehicleType.entries).forEach { type ->
            val chosen = type == selected
            val label = type?.label ?: "Plain pin"
            Surface(
                selected = chosen,
                onClick = { onSelect(type) },
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(
                    if (chosen) 3.dp else 1.dp,
                    if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                ),
                modifier = Modifier.width(104.dp),
            ) {
                Column(Modifier.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(
                        painterResource(type?.picture ?: R.drawable.ic_pushpin),
                        contentDescription = null,
                        modifier = Modifier.size(72.dp),
                    )
                    Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
fun VehicleScreen(viewModel: VehicleViewModel = hiltViewModel()) {
    val form by viewModel.form.collectAsStateWithLifecycle()
    val picture by viewModel.mapPicture.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().imePadding()) {
        ScreenBar("My Vehicle")
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MapPicturePicker(picture, viewModel::choosePicture)
            Field("VIN (17 characters)", form.vin, { v -> viewModel.edit { it.copy(vin = v) } }, Capitals, form.vinError)
            Field("Make", form.make, { v -> viewModel.edit { it.copy(make = v) } })
            Field("Model", form.model, { v -> viewModel.edit { it.copy(model = v) } })
            Field(
                "Year",
                form.year,
                { v -> viewModel.edit { it.copy(year = v) } },
                KeyboardOptions(keyboardType = KeyboardType.Number),
                form.yearError,
            )
            Field("Color", form.color, { v -> viewModel.edit { it.copy(color = v) } })
            Field("License plate", form.plate, { v -> viewModel.edit { it.copy(plate = v) } }, Capitals)
            Field("Plate state", form.plateRegion, { v -> viewModel.edit { it.copy(plateRegion = v) } }, Capitals)
            Button(onClick = viewModel::save, modifier = Modifier.fillMaxWidth()) { Text("Save vehicle") }
            TextButton(onClick = viewModel::remove) { Text("Remove vehicle") }
            form.message?.let { Text(it) }
        }
    }
}
