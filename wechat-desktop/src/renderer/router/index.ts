import { createRouter, createWebHashHistory, type RouteRecordRaw } from 'vue-router';
import { useUserStore } from '@/store/user';

const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'Login',
    component: () => import('@/views/auth/LoginPage.vue'),
    meta: { public: true },
  },
  {
    path: '/register',
    name: 'Register',
    component: () => import('@/views/auth/RegisterPage.vue'),
    meta: { public: true },
  },
  {
    path: '/',
    name: 'Main',
    component: () => import('@/views/main/MainLayout.vue'),
    redirect: '/chat',
    children: [
      { path: 'chat', name: 'Chat', component: () => import('@/views/chat/ChatPage.vue') },
      {
        path: 'friends',
        name: 'Friends',
        component: () => import('@/views/friends/FriendsPage.vue'),
      },
      {
        path: 'groups',
        name: 'Groups',
        component: () => import('@/views/groups/GroupsPage.vue'),
      },
      {
        path: 'moments',
        name: 'Moments',
        component: () => import('@/views/moments/MomentsPage.vue'),
      },
      {
        path: 'moments/user/:userId',
        name: 'user-moments',
        component: () => import('@/views/moments/UserMomentsPage.vue'),
      },
      {
        path: 'cloud',
        name: 'Cloud',
        component: () => import('@/views/cloud/CloudPage.vue'),
      },
      {
        path: 'profile',
        name: 'Profile',
        component: () => import('@/views/profile/ProfilePage.vue'),
      },
    ],
  },
  { path: '/:pathMatch(.*)*', redirect: '/' },
];

export const router = createRouter({
  history: createWebHashHistory(),
  routes,
});

// 路由守卫：阻止未登录用户访问受保护页面
router.beforeEach((to, _from, next) => {
  const userStore = useUserStore();
  const isPublic = to.meta.public === true;
  if (!isPublic && !userStore.isLoggedIn) {
    next({ name: 'Login', query: { redirect: to.fullPath } });
  } else if (isPublic && userStore.isLoggedIn && (to.name === 'Login' || to.name === 'Register')) {
    next({ name: 'Main' });
  } else {
    next();
  }
});