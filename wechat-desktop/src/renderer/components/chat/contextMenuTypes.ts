import type { Component } from 'vue';

/** 右键菜单项（ChatContextMenu 与调用方共用） */
export interface ContextMenuItem {
  key: string;
  label: string;
  icon?: Component;
  danger?: boolean;
  disabled?: boolean;
  /** 该项之前是否画一条分隔线 */
  divided?: boolean;
}
