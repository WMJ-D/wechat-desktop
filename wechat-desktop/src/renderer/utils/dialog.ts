import { ElMessage, ElMessageBox } from 'element-plus';

/**
 * 全局弹窗工具：统一通过函数式 API 渲染到 body（系统顶层）
 * 业务组件禁止在内部渲染 Modal，统一调用本模块
 */

export function showConfirm(title: string, message: string): Promise<boolean> {
  return ElMessageBox.confirm(message, title, {
    confirmButtonText: '确定',
    cancelButtonText: '取消',
    type: 'warning',
    appendTo: document.body,
  })
    .then(() => true)
    .catch(() => false);
}

export function showDangerConfirm(title: string, message: string): Promise<boolean> {
  return ElMessageBox.confirm(message, title, {
    confirmButtonText: '确定',
    cancelButtonText: '取消',
    type: 'error',
    confirmButtonClass: 'el-button--danger',
    appendTo: document.body,
  })
    .then(() => true)
    .catch(() => false);
}

export function showPrompt(
  title: string,
  message: string,
  options?: {
    placeholder?: string;
    defaultValue?: string;
    maxLength?: number;
  },
): Promise<string | null> {
  return ElMessageBox.prompt(message, title, {
    confirmButtonText: '确定',
    cancelButtonText: '取消',
    inputPlaceholder: options?.placeholder,
    inputValue: options?.defaultValue,
    inputValidator: (value) => {
      if (options?.maxLength && value && value.length > options.maxLength) {
        return `长度不能超过 ${options.maxLength} 字`;
      }
      return true;
    },
    appendTo: document.body,
  })
    .then((r) => r.value ?? '')
    .catch(() => null);
}

export function showSuccess(message: string): void {
  ElMessage.success(message);
}

export function showError(message: string): void {
  ElMessage.error(message);
}

export function showWarning(message: string): void {
  ElMessage.warning(message);
}

export function showInfo(message: string): void {
  ElMessage.info(message);
}