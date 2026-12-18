<template>
  <el-select
    v-model="innerValue"
    filterable
    remote
    :remote-method="handleRemoteSearch"
    clearable
    :loading="loading"
    :placeholder="placeholder"
    :disabled="disabled"
    style="width: 100%"
    @visible-change="handleVisibleChange"
  >
    <el-option
      v-for="item in options"
      :key="item.catId"
      :label="buildLabel(item)"
      :value="item.catId"
    >
      <span class="cat-select-name">{{ item.catName }}</span>
      <el-tag v-if="isDuplicate(item)" size="small" type="warning" effect="plain" class="cat-select-dup">重名</el-tag>
      <span class="cat-select-label" v-if="item.archiveNo">（{{ item.archiveNo }}）</span>
      <!-- 重名时补上病房和状态，开处方选猫不用背编号 -->
      <span v-if="isDuplicate(item)" class="cat-select-extra">{{ duplicateExtra(item) }}</span>
      <span v-if="item.breed" class="cat-select-breed">{{ item.breed }}</span>
    </el-option>
    <template #empty>
      <div class="cat-select-empty">暂无可选猫咪</div>
    </template>
  </el-select>
</template>

<script setup name="CatSelect">
import { listCatProfile, getCatProfile } from "@/api/cat/profile"
import { listCatWard } from "@/api/cat/ward"
import { formatCatLabel, onMasterDataChanged, MASTER_KIND } from "@/utils/catCache"

/**
 * 猫咪选择器：用「名字（档案编号）」展示，避免表单里只能看到一个数字 id。
 * 用法：<cat-select v-model="form.catId" />
 */
const props = defineProps({
  modelValue: {
    type: [Number, String],
    default: undefined
  },
  placeholder: {
    type: String,
    default: "请选择猫咪（可输入编号或名字搜索）"
  },
  disabled: {
    type: Boolean,
    default: false
  }
})
const emit = defineEmits(["update:modelValue", "change"])

const options = ref([])
const defaultLoading = ref(false)
const searchLoading = ref(false)
const loading = computed(() => defaultLoading.value || searchLoading.value)
const loaded = ref(false)
// 下拉默认展示最近 500 只；输入时走服务端 keyword 全库搜，档案超过 500 也不会漏
let defaultOptions = []
let searchKeyword = ''
let defaultSeq = 0
let searchSeq = 0
let searchTimer = null

// 重名提示：名字相同的猫在下拉里标「重名」，并补上病房 + 状态方便区分
const { proxy } = getCurrentInstance()
const { cat_status } = proxy.useDict('cat_status')
const wards = ref([])
const nameCount = computed(() => {
  const map = new Map()
  options.value.forEach(item => {
    const name = String(item.catName || '').trim()
    if (name) map.set(name, (map.get(name) || 0) + 1)
  })
  return map
})

function isDuplicate(item) {
  // 后端列表接口带 duplicateName；单条补录或旧数据没有该字段时，退回用当前下拉里的重名数判断
  if (item.duplicateName !== undefined && item.duplicateName !== null) {
    return !!item.duplicateName
  }
  return (nameCount.value.get(String(item.catName || '').trim()) || 0) > 1
}

function wardName(wardId) {
  const ward = wards.value.find(w => String(w.wardId) === String(wardId))
  return ward ? ward.wardName : ''
}

function statusLabel(status) {
  const dict = (cat_status.value || []).find(d => String(d.value) === String(status))
  return dict ? dict.label : ''
}

function duplicateExtra(item) {
  return [wardName(item.wardId), statusLabel(item.status)].filter(Boolean).join(' · ')
}

// 猫咪列表有效期：新增猫咪档案后，别的页面已挂载的选择器不能一直用旧列表
const CACHE_TTL = 60 * 1000
let loadedAt = 0

function isStale() {
  return !loadedAt || Date.now() - loadedAt >= CACHE_TTL
}

const innerValue = computed({
  get: () => (props.modelValue === undefined || props.modelValue === null ? undefined : props.modelValue),
  set: (val) => {
    emit("update:modelValue", val)
    // 需要「选完猫再做点别的」的页面（如站内诊断要带出来源基地/默认初诊复诊）监听它
    emit("change", val)
  }
})

// 全站统一写法：名字（档案编号）；重名时再补病房 · 状态
function buildLabel(item) {
  const label = formatCatLabel(item.catName, item.archiveNo)
  if (!isDuplicate(item)) return label
  const extra = duplicateExtra(item)
  return extra ? `${label} · ${extra}` : label
}

function loadOptions(force) {
  if (defaultLoading.value && !force) {
    return
  }
  if (!force && loaded.value && !isStale()) {
    if (!searchKeyword) {
      options.value = defaultOptions
      ensureSelectedPresent()
    }
    return
  }
  const seq = ++defaultSeq
  defaultLoading.value = true
  listCatProfile({ pageNum: 1, pageSize: 500 })
    .then(response => {
      if (seq !== defaultSeq) {
        return
      }
      defaultOptions = response.rows || []
      loaded.value = true
      loadedAt = Date.now()
      // 正在输入搜索词时不覆盖搜索结果
      if (!searchKeyword) {
        options.value = defaultOptions
        ensureSelectedPresent()
      }
    })
    .finally(() => {
      if (seq === defaultSeq) {
        defaultLoading.value = false
      }
    })
}

// 输入关键字：服务端按名字/编号/别名等全库搜，解决默认 500 条之外的老档案选不到
function handleRemoteSearch(query) {
  const kw = String(query || '').trim()
  searchKeyword = kw
  clearTimeout(searchTimer)
  if (!kw) {
    if (loaded.value && !isStale()) {
      options.value = defaultOptions
      ensureSelectedPresent()
    } else {
      loadOptions(true)
    }
    return
  }
  searchTimer = setTimeout(() => {
    if (searchKeyword !== kw) {
      return
    }
    const seq = ++searchSeq
    searchLoading.value = true
    listCatProfile({ pageNum: 1, pageSize: 100, keyword: kw })
      .then(response => {
        if (seq !== searchSeq || searchKeyword !== kw) {
          return
        }
        options.value = response.rows || []
        ensureSelectedPresent()
      })
      .finally(() => {
        if (seq === searchSeq) {
          searchLoading.value = false
        }
      })
  }, 250)
}

// 编辑历史数据时，选中的猫可能不在默认列表里（已归档/已删除），单独补一条
function ensureSelectedPresent() {
  const id = innerValue.value
  if (id === undefined || id === null || id === "") {
    return
  }
  const exists = options.value.some(item => String(item.catId) === String(id))
  if (exists) {
    return
  }
  getCatProfile(id)
    .then(response => {
      if (response.data) {
        options.value = [response.data, ...options.value]
      }
    })
    .catch(() => {})
}

function handleVisibleChange(visible) {
  if (visible) {
    // 展开时只补拉过期的默认列表；不覆盖当前搜索结果（输入框里可能正带着搜索词）
    if (!loaded.value || isStale()) {
      loadOptions(true)
    } else if (!searchKeyword) {
      options.value = defaultOptions
      ensureSelectedPresent()
    }
  } else {
    // 收起后清掉搜索态；下次展开 Element 会带空词重新触发 remote-method 回到默认列表
    clearTimeout(searchTimer)
    searchKeyword = ''
  }
}

watch(
  () => props.modelValue,
  () => {
    if (loaded.value) {
      ensureSelectedPresent()
    }
  }
)

// 猫咪档案增删改后，本组件的列表也立即重拉（下拉正打开时也能看到新猫）
const offMasterData = onMasterDataChanged(MASTER_KIND.CAT, () => {
  if (loaded.value) {
    loadOptions(true)
  } else {
    loadedAt = 0
  }
})

onMounted(() => {
  loadOptions()
  listCatWard({ pageNum: 1, pageSize: 500 }).then(res => { wards.value = res.rows || [] }).catch(() => {})
})

onBeforeUnmount(() => {
  if (typeof offMasterData === 'function') {
    offMasterData()
  }
})
</script>

<style scoped>
.cat-select-label {
  color: #909399;
  font-size: 12px;
  margin-left: 4px;
  margin-right: 8px;
}
.cat-select-name {
  color: #303133;
}
.cat-select-dup {
  margin-left: 4px;
}
.cat-select-extra {
  color: #909399;
  font-size: 12px;
  margin-right: 8px;
}
.cat-select-breed {
  color: #c0c4cc;
  font-size: 12px;
  float: right;
}
.cat-select-empty {
  padding: 10px 0;
  text-align: center;
  color: #909399;
  font-size: 13px;
}
</style>
