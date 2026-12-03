import { createRoot } from 'react-dom/client';
import { Alert, Button, Card, ConfigProvider, Layout, Menu, Typography } from 'antd';
import { BrowserRouter, Routes, Route } from 'react-router-dom';
import { QueryClient, QueryClientProvider, useQuery } from '@tanstack/react-query';
import { checkBackend } from './api';
import { colors } from './theme';
import 'antd/dist/reset.css';

const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
function Dashboard() {
  const status = useQuery({queryKey: ['status'], queryFn: checkBackend, enabled: false});
  return <Layout style={{ minHeight: '100vh', background: colors.background }}>
    <Layout.Sider theme="light" width={230}>
      <Typography.Title level={3} style={{margin: 20, color: colors.action}}>老板 Admin</Typography.Title>
      <Menu selectedKeys={['foundation']} items={[{key:'foundation', label:'Foundation'}]} />
    </Layout.Sider>
    <Layout.Content style={{padding: 24}}>
      <Typography.Title level={2}>Lao Ban Learning</Typography.Title>
      <Alert type="info" showIcon message="Sprint 0 · Chưa có chức năng quản trị hoặc tài khoản." />
      <Card title="Kiểm tra kết nối" style={{marginTop: 24, maxWidth: 580}}>
        <Button type="primary" loading={status.isFetching} onClick={() => void status.refetch()}>Kiểm tra Backend</Button>
        <Typography.Paragraph style={{marginTop: 16}}>{status.isError ? 'Không kết nối được Backend' : status.data ? 'Backend: UP' : 'Chưa kiểm tra'}</Typography.Paragraph>
      </Card>
    </Layout.Content>
  </Layout>;
}
createRoot(document.getElementById('root')!).render(
  <ConfigProvider theme={{token:{colorPrimary:colors.action,colorBgLayout:colors.background,colorText:colors.ink,borderRadius:12}}}>
    <QueryClientProvider client={queryClient}><BrowserRouter><Routes><Route path="/" element={<Dashboard/>}/></Routes></BrowserRouter></QueryClientProvider>
  </ConfigProvider>
);
