package com.example.ui.screens

import android.graphics.Bitmap
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ai.UploadInputKind
import com.example.ui.viewmodel.SelectedUploadState
import java.util.Locale

private const val UPLOAD_UI_TAG = "UploadTimetableScreen"
private val IMAGE_MIME_FILTERS = arrayOf("image/jpeg", "image/jpg", "image/png", "image/webp", "image/*")

@Composable
fun UploadTimetableScreen(
    uploadState: SelectedUploadState,
    isOnline: Boolean,
    isInitialSetup: Boolean = false,
    onImagePicked: (android.net.Uri) -> Unit,
    onDocumentPicked: (android.net.Uri) -> Unit,
    onPickerError: (String) -> Unit = {},
    onManualTextChanged: (String) -> Unit,
    onClearSelection: () -> Unit,
    onExtractClicked: (useTextInput: Boolean) -> Unit,
    onAddManualOffline: () -> Unit,
    onSkipSetup: (() -> Unit)? = null
) {
    var modeIndex by remember { mutableIntStateOf(0) } // 0 = File Upload, 1 = Paste Text

    val imageDocumentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            modeIndex = 0
            onImagePicked(uri)
        } else {
            Log.d(UPLOAD_UI_TAG, "Files image picker canceled by user")
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            modeIndex = 0
            onImagePicked(uri)
        } else {
            Log.d(UPLOAD_UI_TAG, "Photo picker canceled by user")
        }
    }

    val documentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            modeIndex = 0
            onDocumentPicked(uri)
        } else {
            Log.d(UPLOAD_UI_TAG, "Document picker canceled by user")
        }
    }

    fun launchFilesImagePicker() {
        try {
            imageDocumentPicker.launch(IMAGE_MIME_FILTERS)
        } catch (e: Exception) {
            Log.e(UPLOAD_UI_TAG, "Failed to open Files image picker", e)
            onPickerError("Could not open the Files app to select an image. Make sure a file manager or gallery app is available.")
        }
    }

    fun launchGalleryOrPhotoPicker() {
        try {
            photoPicker.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        } catch (e: Exception) {
            Log.w(UPLOAD_UI_TAG, "PickVisualMedia unavailable; falling back to OpenDocument", e)
            launchFilesImagePicker()
        }
    }

    fun launchDocumentPicker(mimeTypes: Array<String>, label: String) {
        try {
            documentPicker.launch(mimeTypes)
        } catch (e: Exception) {
            Log.e(UPLOAD_UI_TAG, "Failed to open $label picker", e)
            onPickerError("Could not open the file picker for $label.")
        }
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = if (isInitialSetup) "One-Time Timetable Setup" else "Replace Timetable",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = if (isInitialSetup) {
                            "Upload your weekly schedule once. SmartClass saves it permanently and reminds you automatically every day."
                        } else {
                            "Upload a new timetable to update your saved schedule and regenerate reminders."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Banner art
            item {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_upload_banner),
                        contentDescription = "Supported timetable formats: image, PDF, spreadsheet",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(142.dp)
                            .clip(RoundedCornerShape(22.dp)),
                        contentScale = ContentScale.Crop
                    )
                }
            }

            // Offline banner
            if (!isOnline) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.WifiOff, null, tint = MaterialTheme.colorScheme.tertiary)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "You're offline",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                                Text(
                                    text = "AI extraction requires internet. You can still build your timetable manually offline.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                        }
                    }
                }
            }

            // Segmented switcher
            item {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = modeIndex == 0,
                        onClick = { modeIndex = 0 },
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                        modifier = Modifier.testTag("upload_mode_file")
                    ) {
                        Text("Image / PDF / Excel")
                    }
                    SegmentedButton(
                        selected = modeIndex == 1,
                        onClick = { modeIndex = 1 },
                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                        modifier = Modifier.testTag("upload_mode_text")
                    ) {
                        Text("Paste Text")
                    }
                }
            }

            if (modeIndex == 0) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        UploadSourceCard(
                            icon = Icons.Rounded.Image,
                            title = "Photo or Screenshot",
                            subtitle = "JPG, JPEG, PNG, or WEBP from Gallery or Screenshots",
                            accent = MaterialTheme.colorScheme.primary,
                            testTag = "pick_image_button",
                            onClick = { launchGalleryOrPhotoPicker() }
                        )
                        UploadSourceCard(
                            icon = Icons.Rounded.FolderOpen,
                            title = "Browse Image from Files / Downloads",
                            subtitle = "Pick saved timetable images via Android Files app",
                            accent = MaterialTheme.colorScheme.tertiary,
                            testTag = "pick_image_files_button",
                            onClick = { launchFilesImagePicker() }
                        )
                        UploadSourceCard(
                            icon = Icons.Rounded.PictureAsPdf,
                            title = "PDF Document",
                            subtitle = "Text or scanned college timetable PDF (up to 20 MB)",
                            accent = Color(0xFFE11D48),
                            testTag = "pick_pdf_button",
                            onClick = { launchDocumentPicker(arrayOf("application/pdf"), "PDF") }
                        )
                        UploadSourceCard(
                            icon = Icons.Rounded.TableChart,
                            title = "Excel or CSV File",
                            subtitle = ".xlsx spreadsheet, .csv, or .tsv timetable file",
                            accent = MaterialTheme.colorScheme.secondary,
                            testTag = "pick_excel_button",
                            onClick = {
                                launchDocumentPicker(
                                    arrayOf(
                                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                        "application/vnd.ms-excel",
                                        "text/csv",
                                        "text/comma-separated-values",
                                        "text/tab-separated-values",
                                        "text/plain"
                                    ),
                                    "Excel / CSV"
                                )
                            }
                        )
                    }
                }

                if (uploadState.isParsingFile) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(uploadState.parsingStatusMessage, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }

                if (uploadState.payload != null && uploadState.kind != UploadInputKind.TEXT) {
                    item {
                        SelectedFilePreviewCard(
                            fileName = uploadState.fileName,
                            kind = uploadState.kind,
                            mimeType = uploadState.mimeType,
                            fileSizeBytes = uploadState.fileSizeBytes,
                            originalSizeBytes = uploadState.originalSizeBytes,
                            imageWidth = uploadState.imageWidth,
                            imageHeight = uploadState.imageHeight,
                            pdfPageSummary = uploadState.pdfPageSummary,
                            previewBitmap = uploadState.previewBitmap,
                            textSnippet = if (uploadState.kind == UploadInputKind.EXCEL) uploadState.manualText.take(260) else null,
                            onChangeImage = {
                                when (uploadState.kind) {
                                    UploadInputKind.IMAGE -> launchGalleryOrPhotoPicker()
                                    UploadInputKind.PDF -> launchDocumentPicker(arrayOf("application/pdf"), "PDF")
                                    else -> launchFilesImagePicker()
                                }
                            },
                            onClear = onClearSelection
                        )
                    }
                }
            } else {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = uploadState.manualText,
                            onValueChange = onManualTextChanged,
                            label = { Text("Paste timetable text") },
                            placeholder = {
                                Text(
                                    "Example:\nMonday\n8:30 AM - 9:20 AM Mathematics (Dr. Rao, R-204)\n9:20 AM - 10:10 AM Data Science\n10:10 AM - 10:25 AM Short Break"
                                )
                            },
                            minLines = 7,
                            maxLines = 14,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("manual_timetable_text_input")
                        )
                        Text(
                            text = "Gemini AI only extracts what is written — missing timings will be flagged for you to fill in.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (uploadState.parseError != null) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("upload_error_banner")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = uploadState.parseError,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                            TextButton(
                                onClick = { launchFilesImagePicker() },
                                modifier = Modifier.testTag("retry_pick_image_button")
                            ) {
                                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Try another image from Files")
                            }
                        }
                    }
                }
            }

            // Primary AI Extract Action
            item {
                val canExtract = if (modeIndex == 1) {
                    uploadState.manualText.isNotBlank()
                } else {
                    uploadState.payload != null && !uploadState.isParsingFile
                }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { onExtractClicked(modeIndex == 1) },
                        enabled = canExtract,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("extract_with_ai_button")
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Extract Timetable with Gemini AI",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                        )
                    }

                    OutlinedButton(
                        onClick = onAddManualOffline,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("add_manual_offline_button")
                    ) {
                        Icon(Icons.Rounded.EditNote, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Create Manually Without AI")
                    }

                    if (isInitialSetup && onSkipSetup != null) {
                        androidx.compose.material3.TextButton(
                            onClick = onSkipSetup,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("skip_initial_upload_btn")
                        ) {
                            Text("Skip for now and go to Dashboard")
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun UploadSourceCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(accent.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(24.dp))
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SelectedFilePreviewCard(
    fileName: String,
    kind: UploadInputKind,
    mimeType: String,
    fileSizeBytes: Long,
    originalSizeBytes: Long,
    imageWidth: Int,
    imageHeight: Int,
    pdfPageSummary: String?,
    previewBitmap: Bitmap?,
    textSnippet: String?,
    onChangeImage: () -> Unit,
    onClear: () -> Unit
) {
    val formatTag = when (mimeType.lowercase()) {
        "image/jpeg" -> "JPG"
        "image/png" -> "PNG"
        "image/webp" -> "WEBP"
        "application/pdf" -> "PDF"
        else -> kind.label
    }
    val sizeLabel = formatReadableSize(fileSizeBytes)
    val optimizedLabel = if (originalSizeBytes > fileSizeBytes && fileSizeBytes > 0L) {
        "${formatReadableSize(originalSizeBytes)} → $sizeLabel"
    } else {
        sizeLabel
    }
    val metadataLine = buildString {
        append(formatTag)
        if (!pdfPageSummary.isNullOrBlank()) append(" • $pdfPageSummary")
        if (imageWidth > 0 && imageHeight > 0) append(" • ${imageWidth}×${imageHeight}")
        if (optimizedLabel.isNotBlank()) append(" • $optimizedLabel")
        append(" • Ready")
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("selected_file_preview_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = when (kind) {
                            UploadInputKind.IMAGE -> Icons.Rounded.Image
                            UploadInputKind.PDF -> Icons.Rounded.PictureAsPdf
                            else -> Icons.Rounded.Description
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = fileName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        modifier = Modifier.testTag("selected_file_name")
                    )
                    Text(
                        text = metadataLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                IconButton(onClick = onClear, modifier = Modifier.testTag("clear_upload_button")) {
                    Icon(Icons.Rounded.Close, contentDescription = "Remove selected file")
                }
            }

            if (previewBitmap != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 160.dp, max = 300.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = previewBitmap.asImageBitmap(),
                        contentDescription = "Selected timetable preview: $fileName",
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 160.dp, max = 300.dp)
                            .padding(4.dp)
                            .testTag("selected_image_preview"),
                        contentScale = ContentScale.Fit
                    )
                }
            } else if (!textSnippet.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = textSnippet + if (textSnippet.length >= 260) "..." else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp),
                        maxLines = 6
                    )
                }
            }

            if (kind == UploadInputKind.IMAGE || kind == UploadInputKind.PDF) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onChangeImage,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("change_image_button")
                    ) {
                        Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (kind == UploadInputKind.PDF) "Change PDF" else "Change Image")
                    }
                    OutlinedButton(
                        onClick = onClear,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("remove_image_button")
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (kind == UploadInputKind.PDF) "Remove PDF" else "Remove Image")
                    }
                }
            }
        }
    }
}

private fun formatReadableSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val kb = bytes / 1024.0
    return if (kb < 1024.0) {
        String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
    } else {
        String.format(Locale.US, "%.2f MB", kb / 1024.0)
    }
}
