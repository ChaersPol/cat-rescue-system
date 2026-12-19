/**
 * 上传前压缩图片：手机原图动辄 5~10MB，直接传很慢；
 * 等比缩小到最长边 1920px、JPEG 质量 0.8，通常可压到几百 KB，查看依然清晰。
 * 小于 1MB 的图片、非图片、压缩后反而更大时，原样返回。
 */
export function compressImageFile(file, options = {}) {
  const maxEdge = options.maxEdge || 1920
  const quality = options.quality || 0.8
  const minSize = options.minSize || 1024 * 1024
  if (!file || !/^image\//i.test(file.type || '') || file.size <= minSize) {
    return Promise.resolve(file)
  }
  return new Promise(resolve => {
    const url = URL.createObjectURL(file)
    const img = new Image()
    img.onload = () => {
      URL.revokeObjectURL(url)
      try {
        let width = img.naturalWidth || img.width
        let height = img.naturalHeight || img.height
        if (!width || !height) {
          resolve(file)
          return
        }
        const scale = Math.min(1, maxEdge / Math.max(width, height))
        width = Math.max(1, Math.round(width * scale))
        height = Math.max(1, Math.round(height * scale))
        const canvas = document.createElement('canvas')
        canvas.width = width
        canvas.height = height
        const ctx = canvas.getContext('2d')
        // 透明 PNG 转 JPEG 会变黑底，先铺白底
        ctx.fillStyle = '#fff'
        ctx.fillRect(0, 0, width, height)
        ctx.drawImage(img, 0, 0, width, height)
        canvas.toBlob(blob => {
          if (!blob || blob.size >= file.size) {
            resolve(file)
            return
          }
          const name = (file.name || 'image').replace(/\.[^.]+$/, '') + '.jpg'
          resolve(new File([blob], name, { type: 'image/jpeg', lastModified: Date.now() }))
        }, 'image/jpeg', quality)
      } catch (e) {
        resolve(file)
      }
    }
    img.onerror = () => {
      URL.revokeObjectURL(url)
      resolve(file)
    }
    img.src = url
  })
}
