#include <jni.h>
#include <stdbool.h>
#include <stdint.h>
#include <CoreFoundation/CoreFoundation.h>
#include <CoreGraphics/CoreGraphics.h>
#include <ImageIO/ImageIO.h>

static CFDataRef create_cfdata_from_jbytes(JNIEnv *env, jbyteArray array) {
    if (array == NULL) {
        return NULL;
    }
    jsize len = (*env)->GetArrayLength(env, array);
    if (len <= 0) {
        return NULL;
    }
    jbyte *bytes = (*env)->GetByteArrayElements(env, array, NULL);
    if (bytes == NULL) {
        return NULL;
    }
    CFDataRef data = CFDataCreate(kCFAllocatorDefault, (const UInt8 *)bytes, (CFIndex)len);
    (*env)->ReleaseByteArrayElements(env, array, bytes, JNI_ABORT);
    return data;
}

static bool get_cf_int(CFDictionaryRef dict, CFStringRef key, int *out) {
    if (dict == NULL || key == NULL) {
        return false;
    }
    CFTypeRef val = CFDictionaryGetValue(dict, key);
    if (val == NULL || CFGetTypeID(val) != CFNumberGetTypeID()) {
        return false;
    }
    int tmp = 0;
    if (!CFNumberGetValue((CFNumberRef)val, kCFNumberIntType, &tmp)) {
        return false;
    }
    *out = tmp;
    return true;
}

JNIEXPORT jintArray JNICALL Java_com_comics8_shared_image_MacNativeAvifBridge_nativeProbe(
    JNIEnv *env,
    jclass clazz,
    jbyteArray encoded
) {
    (void)clazz;
    CFDataRef data = create_cfdata_from_jbytes(env, encoded);
    if (data == NULL) {
        return NULL;
    }

    CGImageSourceRef src = CGImageSourceCreateWithData(data, NULL);
    CFRelease(data);
    if (src == NULL) {
        return NULL;
    }

    CFDictionaryRef props = CGImageSourceCopyPropertiesAtIndex(src, 0, NULL);
    CFRelease(src);
    if (props == NULL) {
        return NULL;
    }

    int w = 0;
    int h = 0;
    int orientation = 1;
    bool okW = get_cf_int(props, kCGImagePropertyPixelWidth, &w);
    bool okH = get_cf_int(props, kCGImagePropertyPixelHeight, &h);
    (void)get_cf_int(props, kCGImagePropertyOrientation, &orientation);
    CFRelease(props);

    if (!okW || !okH || w <= 0 || h <= 0) {
        return NULL;
    }
    if (orientation >= 5 && orientation <= 8) {
        int tmp = w;
        w = h;
        h = tmp;
    }

    jintArray out = (*env)->NewIntArray(env, 2);
    if (out == NULL) {
        return NULL;
    }
    jint dims[2] = { (jint)w, (jint)h };
    (*env)->SetIntArrayRegion(env, out, 0, 2, dims);
    return out;
}

JNIEXPORT jboolean JNICALL Java_com_comics8_shared_image_MacNativeAvifBridge_nativeDecodeInto(
    JNIEnv *env,
    jclass clazz,
    jbyteArray encoded,
    jint targetWidth,
    jint targetHeight,
    jlong dstAddr,
    jint dstRowBytes
) {
    (void)clazz;
    if (targetWidth <= 0 || targetHeight <= 0 || dstAddr == 0 || dstRowBytes < targetWidth * 4) {
        return JNI_FALSE;
    }

    CFDataRef data = create_cfdata_from_jbytes(env, encoded);
    if (data == NULL) {
        return JNI_FALSE;
    }

    CGImageSourceRef src = CGImageSourceCreateWithData(data, NULL);
    CFRelease(data);
    if (src == NULL) {
        return JNI_FALSE;
    }

    int maxDim = targetWidth > targetHeight ? (int)targetWidth : (int)targetHeight;
    CFNumberRef maxPx = CFNumberCreate(kCFAllocatorDefault, kCFNumberIntType, &maxDim);
    CGImageRef cgImage = NULL;
    if (maxPx != NULL) {
        const void *keys[5] = {
            kCGImageSourceShouldCache,
            kCGImageSourceShouldCacheImmediately,
            kCGImageSourceCreateThumbnailFromImageAlways,
            kCGImageSourceCreateThumbnailWithTransform,
            kCGImageSourceThumbnailMaxPixelSize
        };
        const void *values[5] = {
            kCFBooleanFalse,
            kCFBooleanFalse,
            kCFBooleanTrue,
            kCFBooleanTrue,
            maxPx
        };
        CFDictionaryRef opts = CFDictionaryCreate(
            kCFAllocatorDefault,
            keys,
            values,
            5,
            &kCFTypeDictionaryKeyCallBacks,
            &kCFTypeDictionaryValueCallBacks
        );
        if (opts != NULL) {
            cgImage = CGImageSourceCreateThumbnailAtIndex(src, 0, opts);
            CFRelease(opts);
        }
        CFRelease(maxPx);
    }

    CFRelease(src);
    if (cgImage == NULL) {
        return JNI_FALSE;
    }

    CGColorSpaceRef colorSpace = CGColorSpaceCreateWithName(kCGColorSpaceSRGB);
    if (colorSpace == NULL) {
        colorSpace = CGColorSpaceCreateDeviceRGB();
    }
    if (colorSpace == NULL) {
        CGImageRelease(cgImage);
        return JNI_FALSE;
    }

    uint32_t bitmapInfo = (uint32_t)kCGImageAlphaPremultipliedFirst | (uint32_t)kCGBitmapByteOrder32Little;
    CGContextRef ctx = CGBitmapContextCreate(
        (void *)(uintptr_t)dstAddr,
        (size_t)targetWidth,
        (size_t)targetHeight,
        8,
        (size_t)dstRowBytes,
        colorSpace,
        bitmapInfo
    );
    CGColorSpaceRelease(colorSpace);

    if (ctx == NULL) {
        CGImageRelease(cgImage);
        return JNI_FALSE;
    }

    CGRect dstRect = CGRectMake(0, 0, (CGFloat)targetWidth, (CGFloat)targetHeight);
    CGContextClearRect(ctx, dstRect);
    CGContextSetInterpolationQuality(ctx, kCGInterpolationHigh);
    CGContextDrawImage(ctx, dstRect, cgImage);

    CGContextRelease(ctx);
    CGImageRelease(cgImage);
    return JNI_TRUE;
}
