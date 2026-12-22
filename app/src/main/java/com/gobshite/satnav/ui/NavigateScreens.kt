package com.gobshite.satnav.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Star as OutlinedStar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gobshite.satnav.drive.SearchUi
import com.gobshite.satnav.search.Place
import com.gobshite.satnav.ui.theme.GColors

@Composable
fun NavigateScreen(
    search: SearchUi,
    favourites: List<Place>,
    recents: List<Place>,
    onSearch: (String) -> Unit,
    onPick: (Place) -> Unit,
    onToggleFavourite: (Place) -> Unit,
    onBack: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val keyboard = LocalSoftwareKeyboardController.current
    val doSearch = {
        keyboard?.hide()
        onSearch(query)
    }
    ScreenScaffold("Navigate", onBack) {
        Text("Park up before typing. Postcodes work best, e.g. NG5 6AB.", color = GColors.TextDim, fontSize = 13.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text("Postcode, place or address") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { doSearch() }),
                shape = RoundedCornerShape(18.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = GColors.Accent, unfocusedBorderColor = GColors.Line,
                    cursorColor = GColors.Accent, focusedTextColor = androidx.compose.ui.graphics.Color.White,
                    unfocusedTextColor = androidx.compose.ui.graphics.Color.White,
                ),
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, "Clear") }
                },
            )
            IconButton(onClick = { doSearch() }, modifier = Modifier.size(64.dp)) {
                Icon(Icons.Filled.Search, contentDescription = "Search", tint = GColors.Accent, modifier = Modifier.size(34.dp))
            }
        }

        when {
            search.loading -> Text("Searching…")
            search.error != null -> Text(search.error, color = GColors.Danger)
        }
        if (search.results.isNotEmpty()) {
            Text("Results".uppercase(), color = GColors.Accent, fontWeight = FontWeight.Black, fontSize = 12.sp, letterSpacing = 1.5.sp)
            search.results.forEach { p ->
                PlaceRow(p, favourites.any { it.sameAs(p) }, onPick, onToggleFavourite)
            }
        }
        if (favourites.isNotEmpty()) {
            Text("Favourites".uppercase(), color = GColors.Accent, fontWeight = FontWeight.Black, fontSize = 12.sp, letterSpacing = 1.5.sp, modifier = Modifier.padding(top = 8.dp))
            favourites.forEach { p -> PlaceRow(p, true, onPick, onToggleFavourite) }
        }
        if (recents.isNotEmpty()) {
            Text("Recent".uppercase(), color = GColors.Accent, fontWeight = FontWeight.Black, fontSize = 12.sp, letterSpacing = 1.5.sp, modifier = Modifier.padding(top = 8.dp))
            recents.take(8).forEach { p -> PlaceRow(p, favourites.any { it.sameAs(p) }, onPick, onToggleFavourite) }
        }
        Text(
            "Search: works offline once the offline search is downloaded (OpenStreetMap, OS Code-Point Open). Online: postcodes.io and Photon.",
            color = GColors.TextDim, fontSize = 11.sp, modifier = Modifier.padding(top = 12.dp),
        )
    }
}

@Composable
fun PlaceListScreen(
    title: String,
    emptyText: String,
    places: List<Place>,
    favourites: List<Place>,
    onPick: (Place) -> Unit,
    onToggleFavourite: (Place) -> Unit,
    onBack: () -> Unit,
    onRemove: ((Place) -> Unit)? = null,
) {
    ScreenScaffold(title, onBack) {
        if (places.isEmpty()) Text(emptyText, color = GColors.TextDim)
        places.forEach { p ->
            PlaceRow(p, favourites.any { it.sameAs(p) }, onPick, onToggleFavourite, onRemove)
        }
    }
}

@Composable
fun PlaceRow(
    place: Place,
    isFavourite: Boolean,
    onPick: (Place) -> Unit,
    onToggleFavourite: (Place) -> Unit,
    onRemove: ((Place) -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp)
            .clickable { onPick(place) }.padding(top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(place.name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (place.address.isNotBlank()) Text(place.address, color = GColors.TextDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = { onToggleFavourite(place) }, modifier = Modifier.size(52.dp)) {
            Icon(
                if (isFavourite) Icons.Filled.Star else Icons.Outlined.OutlinedStar,
                contentDescription = if (isFavourite) "Remove favourite" else "Add favourite",
                tint = GColors.Accent,
            )
        }
        onRemove?.let {
            IconButton(onClick = { it(place) }, modifier = Modifier.size(52.dp)) {
                Icon(Icons.Filled.Close, contentDescription = "Remove", tint = GColors.TextDim)
            }
        }
    }
    HorizontalDivider(color = GColors.Line, thickness = 1.dp)
}
