const LONG_SIDE = 1600;
const JPEG_QUALITY = 0.85;
const PHOTO_TYPES = ['image/jpeg', 'image/png'];

async function resized(file: File): Promise<Blob | null> {
  const bitmap = await createImageBitmap(file, { imageOrientation: 'from-image' });
  try {
    const scale = LONG_SIDE / Math.max(bitmap.width, bitmap.height);
    if (scale >= 1) {
      return null;
    }
    const canvas = document.createElement('canvas');
    canvas.width = Math.max(1, Math.round(bitmap.width * scale));
    canvas.height = Math.max(1, Math.round(bitmap.height * scale));
    const context = canvas.getContext('2d');
    if (context === null) {
      return null;
    }
    context.imageSmoothingQuality = 'high';
    context.drawImage(bitmap, 0, 0, canvas.width, canvas.height);
    return await new Promise((resolve) => canvas.toBlob(resolve, file.type, JPEG_QUALITY));
  } finally {
    bitmap.close();
  }
}

export async function shrinkPhoto(file: File): Promise<File> {
  if (!PHOTO_TYPES.includes(file.type)) {
    return file;
  }
  try {
    const blob = await resized(file);
    return blob !== null && blob.type === file.type && blob.size < file.size
      ? new File([blob], file.name, { type: file.type })
      : file;
  } catch {
    return file;
  }
}
