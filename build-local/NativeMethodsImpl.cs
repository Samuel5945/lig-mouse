// 仅用于本机补丁式编译：仓库里的 4 个 [LibraryImport] extern partial 方法
// 依赖 SDK 的源生成器生成实现，纯 csc 没有生成器，这里手写等价实现。
using System;
using System.Runtime.InteropServices;

namespace MouseWithoutBorders.Class
{
    internal partial class NativeMethods
    {
        [DllImport("user32.dll", EntryPoint = "GetShellWindow")]
        private static extern IntPtr GetShellWindowNative();

        internal static partial IntPtr GetShellWindow()
        {
            return GetShellWindowNative();
        }

        [DllImport("user32.dll", EntryPoint = "GetWindowRect", SetLastError = true)]
        [return: MarshalAs(UnmanagedType.Bool)]
        private static extern bool GetWindowRectNative(IntPtr hWnd, out RECT rect);

        internal static partial bool GetWindowRect(IntPtr hWnd, out RECT rect)
        {
            return GetWindowRectNative(hWnd, out rect);
        }

        [DllImport("kernel32.dll", EntryPoint = "QueryFullProcessImageNameW", SetLastError = true, CharSet = CharSet.Unicode)]
        [return: MarshalAs(UnmanagedType.Bool)]
        private static extern bool QueryFullProcessImageNameNative(IntPtr hProcess, uint dwFlags, [Out] char[] lpExeName, ref uint lpdwSize);

        internal static partial bool QueryFullProcessImageName(IntPtr hProcess, QUERY_FULL_PROCESS_NAME_FLAGS dwFlags, char[] lpExeName, ref uint lpdwSize)
        {
            return QueryFullProcessImageNameNative(hProcess, (uint)dwFlags, lpExeName, ref lpdwSize);
        }

        [DllImport("shell32.dll", EntryPoint = "SHQueryUserNotificationState", SetLastError = true)]
        private static extern int SHQueryUserNotificationStateNative(out USER_NOTIFICATION_STATE state);

        internal static partial int SHQueryUserNotificationState(out USER_NOTIFICATION_STATE state)
        {
            return SHQueryUserNotificationStateNative(out state);
        }
    }
}
