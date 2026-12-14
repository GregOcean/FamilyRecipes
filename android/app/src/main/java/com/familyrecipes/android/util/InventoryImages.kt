package com.familyrecipes.android.util
import android.content.Context
import android.net.Uri
import android.graphics.*
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object InventoryImages {
    suspend fun copy(context:Context,uri:Uri):File = copyCompressed(context, uri, maxEdge = 2000, quality = 88)

    /** 聊天图片与相册照片适度压缩：校正 EXIF 旋转，按最长边缩放并以高性价比 JPEG 质量输出（通常 150KB~350KB）。 */
    suspend fun copyCompressed(context:Context, uri:Uri, maxEdge:Int = 1280, quality:Int = 82):File = withContext(Dispatchers.IO) {
        val resolver=context.contentResolver
        val opts=BitmapFactory.Options().apply{inJustDecodeBounds=true}
        resolver.openInputStream(uri).use{BitmapFactory.decodeStream(it,null,opts)}
        require(opts.outWidth>0&&opts.outHeight>0){"Invalid image"}
        opts.inSampleSize=1
        while(maxOf(opts.outWidth,opts.outHeight)/opts.inSampleSize > maxEdge * 2) opts.inSampleSize*=2
        opts.inJustDecodeBounds=false
        var bitmap=resolver.openInputStream(uri).use{BitmapFactory.decodeStream(it,null,opts)}?:error("Invalid image")
        val orientation=resolver.openInputStream(uri).use{if(it==null)1 else android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION,1)}
        if(orientation in 2..8){
            val matrix=Matrix().apply{when(orientation){2->setScale(-1f,1f);3->setRotate(180f);4->setScale(1f,-1f);5->{setRotate(90f);postScale(-1f,1f)};6->setRotate(90f);7->{setRotate(-90f);postScale(-1f,1f)};8->setRotate(-90f)}}
            val rotated=Bitmap.createBitmap(bitmap,0,0,bitmap.width,bitmap.height,matrix,true)
            if(rotated!==bitmap)bitmap.recycle()
            bitmap=rotated
        }
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest > maxEdge) {
            val scale = maxEdge.toFloat() / longest.toFloat()
            val nw = (bitmap.width * scale).toInt().coerceAtLeast(1)
            val nh = (bitmap.height * scale).toInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(bitmap, nw, nh, true)
            if (scaled !== bitmap) bitmap.recycle()
            bitmap = scaled
        }
        val file=File.createTempFile("compressed-img-",".jpg",context.cacheDir)
        try{file.outputStream().use{bitmap.compress(Bitmap.CompressFormat.JPEG,quality,it)}}finally{bitmap.recycle()}
        if(file.length()>8*1024*1024){file.delete();error("Image exceeds 8MB")};file
    }
}
