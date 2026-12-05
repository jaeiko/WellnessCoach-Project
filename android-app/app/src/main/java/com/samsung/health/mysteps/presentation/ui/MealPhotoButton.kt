package com.samsung.health.mysteps.presentation.ui

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddAPhoto
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.util.UUID

@Composable
fun MealPhotoButton(enabled: Boolean, allow: ((() -> Unit) -> Unit), save: suspend (String,String,String)->Unit, notice: (String)->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var choose by remember { mutableStateOf(false) }
    var cameraFile by rememberSaveable { mutableStateOf<String?>(null) }
    fun read(uri: Uri, temporary: File?=null) {
        val day=LocalDate.now().toString()
        scope.launch {
            try {
                val jpeg=withContext(Dispatchers.IO) {
                    val bitmap=ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver,uri)) { decoder,info,_ ->
                        val size=info.size
                        val scale=minOf(1.0,1280.0/maxOf(size.width,size.height))
                        decoder.setTargetSize(maxOf(1,(size.width*scale).toInt()),maxOf(1,(size.height*scale).toInt()))
                        decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
                    }
                    try {ByteArrayOutputStream().use { out ->
                        check(bitmap.compress(Bitmap.CompressFormat.JPEG,82,out))
                        Base64.encodeToString(out.toByteArray(),Base64.NO_WRAP)
                    }} finally { bitmap.recycle() }
                }
                save(jpeg,UUID.randomUUID().toString(),day)
            } catch(e: CancellationException){throw e}
              catch(_:Exception){notice("식사 사진을 기록하지 못했어요. 연결과 사진을 확인해 주세요.")}
            finally { temporary?.delete() }
        }
    }
    val album=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri-> if(uri!=null)read(uri) }
    val camera=rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val file=cameraFile?.let(::File);cameraFile=null
        if(file!=null && ok)read(FileProvider.getUriForFile(context,context.packageName+".mealphotos",file),file)
        else file?.delete()
    }
    IconButton(onClick={allow { choose=true }},enabled=enabled) { Icon(Icons.Outlined.AddAPhoto,"식사 사진") }
    if(choose) AlertDialog(onDismissRequest={choose=false},title={Text("식사 사진")},text={Text("고른 사진 한 장을 Google Gemini로 보내요. 음식과 양을 추정해 기록하고, 나중에 고칠 수 있어요.")},
        confirmButton={TextButton(onClick={
            choose=false
            try {
                val folder=File(context.cacheDir,"meal-camera").apply { mkdirs() }
                folder.listFiles()?.filter { System.currentTimeMillis()-it.lastModified()>86400000 }?.forEach { it.delete() }
                val file=File.createTempFile("meal-",".jpg",folder);cameraFile=file.absolutePath
                camera.launch(FileProvider.getUriForFile(context,context.packageName+".mealphotos",file))
            } catch(_:Exception){cameraFile?.let { File(it).delete() };cameraFile=null;notice("카메라를 열지 못했어요. 사진첩에서 고를 수 있어요.")}
        }){Text("사진 찍기")}},dismissButton={TextButton(onClick={choose=false;album.launch("image/*")}){Text("사진첩에서 고르기")}})
}
