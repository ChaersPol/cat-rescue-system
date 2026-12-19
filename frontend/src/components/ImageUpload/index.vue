<template>
  <div class="component-upload-image">
    <el-upload
      multiple
      :disabled="disabled"
      :action="uploadImgUrl"
      list-type="picture-card"
      :on-success="handleUploadSuccess"
      :before-upload="handleBeforeUpload"
      :data="data"
      :limit="limit"
      :on-error="handleUploadError"
      :on-exceed="handleExceed"
      ref="imageUpload"
      :before-remove="handleDelete"
      :show-file-list="true"
      :headers="headers"
      :file-list="fileList"
      :on-preview="handlePictureCardPreview"
      :class="{ hide: fileList.length >= limit, 'show-upload-time': showUploadTime }"
      accept="image/*"
    >
      <el-icon class="avatar-uploader-icon"><plus /></el-icon>
    </el-upload>
    <!-- 手机端：直接调起后置相机拍照，不用先进文件选择器再翻相册 -->
    <input ref="cameraInput" type="file" accept="image/*" capture="environment" class="camera-input" @change="onCameraChange" />
    <div v-if="isMobile && !disabled" class="camera-bar">
      <el-button type="primary" plain size="small" icon="Camera" :disabled="fileList.length >= limit" @click="triggerCamera">直接拍照</el-button>
      <span class="camera-bar-tip">拍照/选图后自动压缩上传，也可点「+」从相册选择</span>
    </div>
    <!-- 上传提示 -->
    <div class="el-upload__tip form-tip" v-if="showTip && !disabled">
      请上传
      <template v-if="fileSize">
        大小不超过 <b>{{ fileSize }}MB</b>
      </template>
      <template v-if="fileType">
        格式为 <b>{{ fileType.join("/") }}</b>
      </template>
      的文件
    </div>

    <el-dialog
      v-model="dialogVisible"
      title="预览"
      width="800px"
      append-to-body
    >
      <img
        :src="dialogImageUrl"
        style="display: block; max-width: 100%; margin: 0 auto"
      />
    </el-dialog>
  </div>
</template>

<script setup>
import { getToken } from "@/utils/auth"
import { isExternal } from "@/utils/validate"
import { deleteUploadFile } from "@/api/common"
import { uploadTimeLabel } from "@/utils/photoTime"
import { compressImageFile } from "@/utils/imageCompress"
import Sortable from 'sortablejs'

const props = defineProps({
  modelValue: [String, Object, Array],
  // 上传接口地址
  action: {
    type: String,
    default: "/common/upload"
  },
  // 上传携带的参数
  data: {
    type: Object
  },
  // 图片数量限制
  limit: {
    type: Number,
    default: 5
  },
  // 大小限制(MB)
  fileSize: {
    type: Number,
    default: 5
  },
  // 文件类型, 例如['png', 'jpg', 'jpeg']
  fileType: {
    type: Array,
    default: () => ["png", "jpg", "jpeg"]
  },
  // 是否显示提示
  isShowTip: {
    type: Boolean,
    default: true
  },
  // 禁用组件（仅查看图片）
  disabled: {
    type: Boolean,
    default: false
  },
  // 拖动排序
  drag: {
    type: Boolean,
    default: true
  },
  // 在每张图片底部标出上传时间（用药照片这类要区分是哪一次上传的场景才开）
  showUploadTime: {
    type: Boolean,
    default: false
  },
  // 文件名里解析不到上传时间时的兜底，一般传后端记录的组级上传时间
  fallbackUploadTime: {
    type: String,
    default: ""
  }
})

const { proxy } = getCurrentInstance()
const emit = defineEmits()
const number = ref(0)
const uploadList = ref([])
const dialogImageUrl = ref("")
const dialogVisible = ref(false)
const baseUrl = import.meta.env.VITE_APP_BASE_API
const uploadImgUrl = ref(import.meta.env.VITE_APP_BASE_API + props.action) // 上传的图片服务器地址
const headers = ref({ Authorization: "Bearer " + getToken() })
const fileList = ref([])
const cameraInput = ref(null)
// 手机端才显示「直接拍照」按钮，电脑端保持原来的上传框
const isMobile = typeof navigator !== 'undefined' && /Android|iPhone|iPad|iPod|Mobile/i.test(navigator.userAgent || '')
const showTip = computed(
  () => props.isShowTip && (props.fileType || props.fileSize)
)

watch(() => props.modelValue, val => {
  if (val) {
    // 首先将值转为数组
    const list = Array.isArray(val) ? val : props.modelValue.split(",")
    // 然后将数组转为对象数组
    fileList.value = list.map(item => {
      if (typeof item === "string") {
        if (item.indexOf(baseUrl) === -1 && !isExternal(item)) {
          item = { name: baseUrl + item, url: baseUrl + item }
        } else {
          item = { name: item, url: item }
        }
      }
      return item
    })
  } else {
    fileList.value = []
    return []
  }
},{ deep: true, immediate: true })

// 上传前loading加载
async function handleBeforeUpload(file) {
  let isImg = false
  if (props.fileType.length) {
    let fileExtension = ""
    if (file.name.lastIndexOf(".") > -1) {
      fileExtension = file.name.slice(file.name.lastIndexOf(".") + 1)
    }
    isImg = props.fileType.some(type => {
      if (file.type.indexOf(type) > -1) return true
      if (fileExtension && fileExtension.indexOf(type) > -1) return true
      return false
    })
  } else {
    isImg = file.type.indexOf("image") > -1
  }
  if (!isImg) {
    proxy.$modal.msgError(`文件格式不正确，请上传${props.fileType.join("/")}图片格式文件!`)
    return false
  }
  if (file.name.includes(',')) {
    proxy.$modal.msgError('文件名不正确，不能包含英文逗号!')
    return false
  }
  if (props.fileSize) {
    const isLt = file.size / 1024 / 1024 < props.fileSize
    if (!isLt) {
      proxy.$modal.msgError(`上传头像图片大小不能超过 ${props.fileSize} MB!`)
      return false
    }
  }
  proxy.$modal.loading("正在上传图片，请稍候...")
  number.value++
  // 返回压缩后的图片文件（el-upload 会用返回值替换原文件上传）；压缩失败则按原图上传
  return await compressImageFile(file)
}

// 手机点「直接拍照」：拉起后置相机
function triggerCamera() {
  if (props.disabled || fileList.value.length >= props.limit) return
  if (cameraInput.value) {
    cameraInput.value.value = ''
    cameraInput.value.click()
  }
}

// 相机拍完：交给 el-upload 走同一套校验、压缩、上传、回显流程
function onCameraChange(e) {
  const input = e.target
  const file = input.files && input.files[0]
  input.value = ''
  if (!file) return
  if (props.disabled) return
  if (fileList.value.length >= props.limit) {
    handleExceed()
    return
  }
  proxy.$refs.imageUpload.handleStart(file)
  nextTick(() => {
    proxy.$refs.imageUpload.submit()
  })
}

// 文件个数超出
function handleExceed() {
  proxy.$modal.msgError(`上传文件数量不能超过 ${props.limit} 个!`)
}

// 上传成功回调
function handleUploadSuccess(res, file) {
  if (res.code === 200) {
    uploadList.value.push({ name: res.fileName, url: res.fileName })
    uploadedSuccessfully()
  } else {
    number.value--
    proxy.$modal.closeLoading()
    proxy.$modal.msgError(res.msg)
    proxy.$refs.imageUpload.handleRemove(file)
    uploadedSuccessfully()
  }
}

// 删除图片
function handleDelete(file) {
  const findex = fileList.value.map(f => f.name).indexOf(file.name)
  if (findex > -1 && uploadList.value.length === number.value) {
    const removed = fileList.value[findex]
    fileList.value.splice(findex, 1)
    emit("update:modelValue", listToString(fileList.value))
    // 页面删掉的同时，把磁盘上的文件也删掉，否则服务器会越堆越多
    removeOnServer(removed && removed.url)
    return false
  }
}

/** 调用后端真实删除（失败不阻塞表单，定时清理任务会兜底） */
function removeOnServer(url) {
  if (!url) return
  deleteUploadFile(url).catch(() => {})
}

// 上传结束处理
function uploadedSuccessfully() {
  if (number.value > 0 && uploadList.value.length === number.value) {
    fileList.value = fileList.value.filter(f => f.url !== undefined).concat(uploadList.value)
    uploadList.value = []
    number.value = 0
    emit("update:modelValue", listToString(fileList.value))
    proxy.$modal.closeLoading()
  }
}

// 上传失败
function handleUploadError() {
  proxy.$modal.msgError("上传图片失败")
  proxy.$modal.closeLoading()
}

// 预览
function handlePictureCardPreview(file) {
  dialogImageUrl.value = file.url
  dialogVisible.value = true
}

// 对象转成指定字符串分隔
function listToString(list, separator) {
  let strs = ""
  separator = separator || ","
  for (let i in list) {
    if (undefined !== list[i].url && list[i].url.indexOf("blob:") !== 0) {
      strs += list[i].url.replace(baseUrl, "") + separator
    }
  }
  return strs != "" ? strs.substr(0, strs.length - 1) : ""
}

/**
 * 把上传时间打到每张图片底部
 * el-upload 的卡片列表内容由组件内部渲染、没法塞自定义节点，
 * 所以给对应 li 打一个 data-upload-time 标记，再用 CSS ::after 显示出来
 */
function paintUploadTimes() {
  if (!props.showUploadTime) return
  const root = proxy.$refs.imageUpload && proxy.$refs.imageUpload.$el
  if (!root) return
  const items = root.querySelectorAll(".el-upload-list__item")
  items.forEach((li, i) => {
    const file = fileList.value[i]
    const label = file ? uploadTimeLabel(file.url, props.fallbackUploadTime) : ""
    if (label) {
      li.setAttribute("data-upload-time", label)
    } else {
      li.removeAttribute("data-upload-time")
    }
  })
}

watch(fileList, () => nextTick(paintUploadTimes), { deep: true })
watch(() => props.fallbackUploadTime, () => nextTick(paintUploadTimes))

// 初始化拖拽排序
onMounted(() => {
  nextTick(paintUploadTimes)
  if (props.drag && !props.disabled) {
    nextTick(() => {
      const element = proxy.$refs.imageUpload?.$el?.querySelector('.el-upload-list')
      Sortable.create(element, {
        onEnd: (evt) => {
          const movedItem = fileList.value.splice(evt.oldIndex, 1)[0]
          fileList.value.splice(evt.newIndex, 0, movedItem)
          emit('update:modelValue', listToString(fileList.value))
        }
      })
    })
  }
})
</script>

<style scoped lang="scss">
// .el-upload--picture-card 控制加号部分
:deep(.hide .el-upload--picture-card) {
    display: none;
}

:deep(.el-upload.el-upload--picture-card.is-disabled) {
  display: none !important;
}

/* 图片底部的时间条：只有显式开启 showUploadTime 的调用方才出现 */
:deep(.show-upload-time .el-upload-list__item[data-upload-time])::after {
  content: attr(data-upload-time);
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  background: rgba(0, 0, 0, 0.55);
  color: #fff;
  font-size: 11px;
  line-height: 20px;
  text-align: center;
  pointer-events: none;
  z-index: 2;
} 

.camera-input {
  display: none;
}
.camera-bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 8px;
}
.camera-bar-tip {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>