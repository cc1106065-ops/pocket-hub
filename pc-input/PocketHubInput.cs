using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Runtime.InteropServices;
using System.Security.Principal;
using System.Text;
using System.Threading;
using System.Web.Script.Serialization;
using System.Windows.Automation;
using System.Windows.Automation.Text;
using System.Windows.Forms;
using Microsoft.Win32;

namespace PocketHubInput
{
    internal static class Win32Input
    {
        private const uint INPUT_MOUSE = 0;
        private const uint INPUT_KEYBOARD = 1;
        private const uint MOUSEEVENTF_MOVE = 0x0001;
        private const uint MOUSEEVENTF_LEFTDOWN = 0x0002;
        private const uint MOUSEEVENTF_LEFTUP = 0x0004;
        private const uint MOUSEEVENTF_RIGHTDOWN = 0x0008;
        private const uint MOUSEEVENTF_RIGHTUP = 0x0010;
        private const uint MOUSEEVENTF_WHEEL = 0x0800;
        private const uint MOUSEEVENTF_ABSOLUTE = 0x8000;
        private const uint KEYEVENTF_EXTENDEDKEY = 0x0001;
        private const uint KEYEVENTF_KEYUP = 0x0002;
        private const uint KEYEVENTF_UNICODE = 0x0004;

        private const ushort VK_BACK = 0x08;
        private const ushort VK_TAB = 0x09;
        private const ushort VK_RETURN = 0x0D;
        private const ushort VK_CONTROL = 0x11;
        private const ushort VK_MENU = 0x12;
        private const ushort VK_SNAPSHOT = 0x2C;
        private const ushort VK_ESCAPE = 0x1B;
        private const ushort VK_A = 0x41;
        private const ushort VK_C = 0x43;
        private const ushort VK_V = 0x56;
        private const ushort VK_Z = 0x5A;
        private const ushort VK_SHIFT = 0x10;
        private const ushort VK_LWIN = 0x5B;
        private const ushort VK_DELETE = 0x2E;
        private const ushort VK_0 = 0x30;
        private const ushort VK_D = 0x44;
        private const ushort VK_S = 0x53;
        private const ushort VK_W = 0x57;
        private const ushort VK_X = 0x58;
        private const ushort VK_Y = 0x59;
        private const ushort VK_F4 = 0x73;
        private const ushort VK_F5 = 0x74;
        private const ushort VK_F6 = 0x75;
        private const ushort VK_H = 0x48;
        private const ushort VK_SPACE = 0x20;
        private const ushort VK_LEFT = 0x25;
        private const ushort VK_RIGHT = 0x27;
        private const ushort VK_F = 0x46;
        private const ushort VK_LSHIFT = 0xA0;
        private const ushort VK_LCONTROL = 0xA2;
        private const ushort VK_RCONTROL = 0xA3;
        private const ushort VK_RMENU = 0xA5;
        private const ushort VK_OEM_PLUS = 0xBB;
        private const ushort VK_OEM_MINUS = 0xBD;
        private const ushort VK_VOLUME_MUTE = 0xAD;
        private const ushort VK_VOLUME_DOWN = 0xAE;
        private const ushort VK_VOLUME_UP = 0xAF;
        private const ushort VK_MEDIA_NEXT_TRACK = 0xB0;
        private const ushort VK_MEDIA_PREV_TRACK = 0xB1;
        private const ushort VK_MEDIA_PLAY_PAUSE = 0xB3;

        private const int VK_LBUTTON = 0x01;
        private const int IDC_ARROW = 32512;
        private const int IDC_IBEAM = 32513;
        private const int IDC_WAIT = 32514;
        private const int IDC_CROSS = 32515;
        private const int IDC_SIZENWSE = 32642;
        private const int IDC_SIZENESW = 32643;
        private const int IDC_SIZEWE = 32644;
        private const int IDC_SIZENS = 32645;
        private const int IDC_SIZEALL = 32646;
        private const int IDC_NO = 32648;
        private const int IDC_HAND = 32649;
        private const int IDC_APPSTARTING = 32650;
        private const int SW_RESTORE = 9;
        private const int CURSOR_SHOWING = 0x00000001;

        private static readonly IntPtr HCursorArrow = LoadCursor(IntPtr.Zero, IDC_ARROW);
        private static readonly IntPtr HCursorIBeam = LoadCursor(IntPtr.Zero, IDC_IBEAM);
        private static readonly IntPtr HCursorHand = LoadCursor(IntPtr.Zero, IDC_HAND);
        private static readonly IntPtr HCursorWait = LoadCursor(IntPtr.Zero, IDC_WAIT);
        private static readonly IntPtr HCursorAppStarting = LoadCursor(IntPtr.Zero, IDC_APPSTARTING);
        private static readonly IntPtr HCursorCross = LoadCursor(IntPtr.Zero, IDC_CROSS);
        private static readonly IntPtr HCursorSizeAll = LoadCursor(IntPtr.Zero, IDC_SIZEALL);
        private static readonly IntPtr HCursorSizeNS = LoadCursor(IntPtr.Zero, IDC_SIZENS);
        private static readonly IntPtr HCursorSizeWE = LoadCursor(IntPtr.Zero, IDC_SIZEWE);
        private static readonly IntPtr HCursorSizeNWSE = LoadCursor(IntPtr.Zero, IDC_SIZENWSE);
        private static readonly IntPtr HCursorSizeNESW = LoadCursor(IntPtr.Zero, IDC_SIZENESW);
        private static readonly IntPtr HCursorNo = LoadCursor(IntPtr.Zero, IDC_NO);

        [StructLayout(LayoutKind.Sequential)]
        private struct INPUT
        {
            public uint type;
            public InputUnion u;
        }

        [StructLayout(LayoutKind.Explicit)]
        private struct InputUnion
        {
            [FieldOffset(0)]
            public MOUSEINPUT mi;
            [FieldOffset(0)]
            public KEYBDINPUT ki;
            [FieldOffset(0)]
            public HARDWAREINPUT hi;
        }

        [StructLayout(LayoutKind.Sequential)]
        private struct MOUSEINPUT
        {
            public int dx;
            public int dy;
            public uint mouseData;
            public uint dwFlags;
            public uint time;
            public IntPtr dwExtraInfo;
        }

        [StructLayout(LayoutKind.Sequential)]
        private struct KEYBDINPUT
        {
            public ushort wVk;
            public ushort wScan;
            public uint dwFlags;
            public uint time;
            public IntPtr dwExtraInfo;
        }

        [StructLayout(LayoutKind.Sequential)]
        private struct HARDWAREINPUT
        {
            public uint uMsg;
            public ushort wParamL;
            public ushort wParamH;
        }

        [StructLayout(LayoutKind.Sequential)]
        private struct POINT
        {
            public int x;
            public int y;
        }

        [StructLayout(LayoutKind.Sequential)]
        private struct RECT
        {
            public int left;
            public int top;
            public int right;
            public int bottom;
        }

        [StructLayout(LayoutKind.Sequential)]
        private struct CURSORINFO
        {
            public int cbSize;
            public int flags;
            public IntPtr hCursor;
            public POINT ptScreenPos;
        }

        [StructLayout(LayoutKind.Sequential)]
        private struct GUITHREADINFO
        {
            public int cbSize;
            public int flags;
            public IntPtr hwndActive;
            public IntPtr hwndFocus;
            public IntPtr hwndCapture;
            public IntPtr hwndMenuOwner;
            public IntPtr hwndMoveSize;
            public IntPtr hwndCaret;
            public RECT rcCaret;
        }

        [DllImport("user32.dll", SetLastError = true)]
        private static extern uint SendInput(uint nInputs, INPUT[] pInputs, int cbSize);

        [DllImport("user32.dll")]
        private static extern void keybd_event(byte bVk, byte bScan, uint dwFlags, UIntPtr dwExtraInfo);

        [DllImport("user32.dll")]
        private static extern uint MapVirtualKey(uint uCode, uint uMapType);

        [DllImport("user32.dll")]
        private static extern bool GetCursorPos(out POINT lpPoint);

        [DllImport("user32.dll")]
        private static extern bool SetCursorPos(int X, int Y);

        [DllImport("user32.dll")]
        public static extern bool SetProcessDPIAware();

        [DllImport("user32.dll")]
        public static extern IntPtr GetDC(IntPtr hWnd);

        [DllImport("user32.dll")]
        public static extern int ReleaseDC(IntPtr hWnd, IntPtr hDC);

        [DllImport("gdi32.dll")]
        public static extern int SetStretchBltMode(IntPtr hdc, int iStretchMode);

        [DllImport("gdi32.dll")]
        public static extern bool StretchBlt(IntPtr hdcDest, int nXOriginDest, int nYOriginDest, int nWidthDest, int nHeightDest, IntPtr hdcSrc, int nXOriginSrc, int nYOriginSrc, int nWidthSrc, int nHeightSrc, uint dwRop);

        [DllImport("gdi32.dll")]
        public static extern bool BitBlt(IntPtr hdcDest, int nXOriginDest, int nYOriginDest, int nWidth, int nHeight, IntPtr hdcSrc, int nXOriginSrc, int nYOriginSrc, uint dwRop);

        [DllImport("gdi32.dll")]
        public static extern bool SetBrushOrgEx(IntPtr hdc, int nXOrg, int nYOrg, IntPtr lppt);

        [DllImport("user32.dll")]
        public static extern bool LockWorkStation();

        [DllImport("user32.dll")]
        public static extern IntPtr GetForegroundWindow();

        [DllImport("user32.dll")]
        private static extern bool GetWindowRect(IntPtr hWnd, out RECT lpRect);

        [DllImport("dwmapi.dll")]
        private static extern int DwmGetWindowAttribute(IntPtr hwnd, int dwAttribute, out RECT pvAttribute, int cbAttribute);

        public static Bitmap CaptureWindowBitmap(IntPtr hWnd)
        {
            if (hWnd == IntPtr.Zero || !IsWindow(hWnd)) return null;
            RECT r = new RECT();
            int hr = -1;
            try { hr = DwmGetWindowAttribute(hWnd, 9, out r, Marshal.SizeOf(typeof(RECT))); } catch { }
            Rectangle screenBounds = Screen.PrimaryScreen.Bounds;
            if (hr != 0 || (r.right - r.left) <= 4 || (r.bottom - r.top) <= 4 ||
                r.right > screenBounds.Right + 64 || r.bottom > screenBounds.Bottom + 64)
            {
                if (!GetWindowRect(hWnd, out r)) return null;
            }
            int w = r.right - r.left;
            int h = r.bottom - r.top;
            if (w <= 4 || h <= 4) return null;
            Bitmap bmp = new Bitmap(w, h);
            using (Graphics g = Graphics.FromImage(bmp))
            {
                g.CopyFromScreen(r.left, r.top, 0, 0, new Size(w, h), CopyPixelOperation.SourceCopy);
            }
            return bmp;
        }

        public static Bitmap CaptureFullScreenBitmap()
        {
            Rectangle bounds = Screen.PrimaryScreen.Bounds;
            Bitmap bmp = new Bitmap(bounds.Width, bounds.Height);
            using (Graphics g = Graphics.FromImage(bmp))
            {
                g.CopyFromScreen(bounds.Left, bounds.Top, 0, 0, bounds.Size, CopyPixelOperation.SourceCopy);
            }
            return bmp;
        }

        [DllImport("user32.dll")]
        public static extern bool IsWindow(IntPtr hWnd);

        [DllImport("user32.dll")]
        private static extern bool IsIconic(IntPtr hWnd);

        [DllImport("user32.dll")]
        private static extern bool ShowWindow(IntPtr hWnd, int nCmdShow);

        [DllImport("user32.dll")]
        private static extern bool SetForegroundWindow(IntPtr hWnd);

        [DllImport("user32.dll")]
        private static extern bool BringWindowToTop(IntPtr hWnd);

        [DllImport("user32.dll")]
        private static extern uint GetWindowThreadProcessId(IntPtr hWnd, out uint lpdwProcessId);

        [DllImport("user32.dll")]
        private static extern bool AttachThreadInput(uint idAttach, uint idAttachTo, bool fAttach);

        [DllImport("kernel32.dll")]
        private static extern uint GetCurrentThreadId();

        [DllImport("user32.dll", CharSet = CharSet.Unicode)]
        private static extern int GetWindowText(IntPtr hWnd, StringBuilder lpString, int nMaxCount);

        [DllImport("user32.dll")]
        private static extern IntPtr WindowFromPoint(POINT Point);

        [DllImport("user32.dll")]
        private static extern IntPtr GetAncestor(IntPtr hwnd, uint gaFlags);

        [DllImport("user32.dll", CharSet = CharSet.Unicode)]
        private static extern int GetClassName(IntPtr hWnd, StringBuilder lpClassName, int nMaxCount);

        public static void ActivateWindowUnderCursor(IntPtr selfHwnd)
        {
            ActivateWindowUnderCursor(selfHwnd, false);
        }

        public static void ActivateWindowUnderCursor(IntPtr selfHwnd, bool forceRaise)
        {
            try
            {
                POINT pt = new POINT();
                if (!GetCursorPos(out pt)) return;
                IntPtr child = WindowFromPoint(pt);
                if (child == IntPtr.Zero) return;
                IntPtr top = GetAncestor(child, 2); // GA_ROOT
                if (top == IntPtr.Zero) top = child;
                if (top == IntPtr.Zero || !IsWindow(top) || top == selfHwnd) return;
                IntPtr fg = GetForegroundWindow();
                if (top == fg && !forceRaise) return;

                StringBuilder cls = new StringBuilder(64);
                GetClassName(top, cls, cls.Capacity);
                string clsName = cls.ToString();
                if (clsName == "Progman" || clsName == "WorkerW" || clsName == "Shell_TrayWnd" || clsName == "Shell_SecondaryTrayWnd")
                {
                    return;
                }

                uint pidIgnored;
                uint fgTid = fg != IntPtr.Zero ? GetWindowThreadProcessId(fg, out pidIgnored) : 0;
                uint tgtTid = GetWindowThreadProcessId(top, out pidIgnored);
                uint curTid = GetCurrentThreadId();
                bool a1 = false, a2 = false;
                try
                {
                    if (fgTid != 0 && fgTid != curTid) a1 = AttachThreadInput(curTid, fgTid, true);
                    if (tgtTid != 0 && tgtTid != curTid) a2 = AttachThreadInput(curTid, tgtTid, true);
                    if (IsIconic(top)) ShowWindow(top, SW_RESTORE);
                    BringWindowToTop(top);
                    SetForegroundWindow(top);
                    // 若 Windows 前台锁或残留 Z-order 拦截了切前台，执行瞬时置顶再取消置顶，确保一次切到最前且不残留置顶
                    if (GetForegroundWindow() != top || forceRaise)
                    {
                        SetWindowPos(top, HWND_TOPMOST, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE);
                        SetWindowPos(top, HWND_NOTOPMOST, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE);
                        BringWindowToTop(top);
                        SetForegroundWindow(top);
                    }
                }
                finally
                {
                    if (a2) AttachThreadInput(curTid, tgtTid, false);
                    if (a1) AttachThreadInput(curTid, fgTid, false);
                }
            }
            catch { }
        }

        public static bool GetCursorPosition(out int x, out int y)
        {
            POINT pt = new POINT();
            if (GetCursorPos(out pt))
            {
                x = pt.x;
                y = pt.y;
                return true;
            }
            x = 0;
            y = 0;
            return false;
        }

        public static bool TrySwitchHoverTab(IntPtr selfHwnd, ref string lastTabKey, ref int lastTabSwitchTick)
        {
            try
            {
                if (IsLeftMouseDown()) return false;
                if ((GetAsyncKeyState(0x02) & 0x8000) != 0) return false;
                POINT pt = new POINT();
                if (!GetCursorPos(out pt)) return false;
                IntPtr child = WindowFromPoint(pt);
                if (child == IntPtr.Zero) return false;
                IntPtr top = GetAncestor(child, 2); // GA_ROOT
                if (top == IntPtr.Zero) top = child;
                if (top == IntPtr.Zero || !IsWindow(top) || top == selfHwnd) return false;

                StringBuilder cls = new StringBuilder(64);
                GetClassName(top, cls, cls.Capacity);
                string clsName = cls.ToString();
                if (clsName == "Progman" || clsName == "WorkerW" || clsName == "Shell_TrayWnd" || clsName == "Shell_SecondaryTrayWnd")
                {
                    return false;
                }

                // Always ensure the window under cursor is foreground first
                if (top != GetForegroundWindow())
                {
                    ActivateWindowUnderCursor(selfHwnd);
                }

                // UI Automation check for browser/app tabs (Chrome, Edge, Electron/AI windows, etc.)
                AutomationElement el = AutomationElement.FromPoint(new System.Windows.Point(pt.x, pt.y));
                if (el == null) return false;

                ControlType ct = el.Current.ControlType;
                if (ct == ControlType.Button) return false;

                string elName = "";
                try { elName = el.Current.Name ?? ""; } catch { }
                if (elName.IndexOf("关闭", StringComparison.OrdinalIgnoreCase) >= 0 ||
                    elName.IndexOf("Close", StringComparison.OrdinalIgnoreCase) >= 0 ||
                    elName.IndexOf("新建标签", StringComparison.OrdinalIgnoreCase) >= 0 ||
                    elName.IndexOf("New Tab", StringComparison.OrdinalIgnoreCase) >= 0)
                {
                    return false;
                }

                AutomationElement tabEl = null;
                AutomationElement cur = el;
                for (int depth = 0; depth < 4 && cur != null; depth++)
                {
                    ControlType curType = cur.Current.ControlType;
                    if (curType == ControlType.Button) return false;
                    if (curType == ControlType.TabItem)
                    {
                        tabEl = cur;
                        break;
                    }
                    cur = TreeWalker.ControlViewWalker.GetParent(cur);
                }
                if (tabEl == null) return false;

                System.Windows.Rect rect = tabEl.Current.BoundingRectangle;
                if (rect.IsEmpty || rect.Width <= 0 || rect.Height <= 0) return false;
                // Exclude right-edge close (x) button area of a tab
                if (rect.Width > 42 && pt.x > rect.Right - 28) return false;

                string tabName = "";
                try { tabName = tabEl.Current.Name ?? ""; } catch { }
                string tabKey = top.ToInt64().ToString() + "|" + tabName + "|" + ((int)rect.Left).ToString();
                int nowTick = Environment.TickCount;
                if (tabKey == lastTabKey && unchecked(nowTick - lastTabSwitchTick) < 1200)
                {
                    return false;
                }

                bool selectedViaPattern = false;
                object patObj;
                if (tabEl.TryGetCurrentPattern(SelectionItemPattern.Pattern, out patObj))
                {
                    SelectionItemPattern sel = patObj as SelectionItemPattern;
                    if (sel != null)
                    {
                        if (sel.Current.IsSelected)
                        {
                            lastTabKey = tabKey;
                            return false;
                        }
                        try
                        {
                            sel.Select();
                            Thread.Sleep(25);
                            if (sel.Current.IsSelected)
                            {
                                selectedViaPattern = true;
                            }
                        }
                        catch { }
                    }
                }
                if (!selectedViaPattern)
                {
                    SendMouseButton("left", "click");
                }
                lastTabKey = tabKey;
                lastTabSwitchTick = Environment.TickCount;
                return true;
            }
            catch { }
            return false;
        }

        [DllImport("user32.dll")]
        private static extern short GetAsyncKeyState(int vKey);

        [DllImport("user32.dll")]
        private static extern bool GetCursorInfo(ref CURSORINFO pci);

        [DllImport("user32.dll")]
        private static extern IntPtr LoadCursor(IntPtr hInstance, int lpCursorName);

        [DllImport("user32.dll")]
        private static extern bool GetGUIThreadInfo(uint idThread, ref GUITHREADINFO lpgui);

        [DllImport("winmm.dll")]
        public static extern uint timeBeginPeriod(uint uPeriod);

        [DllImport("winmm.dll")]
        public static extern uint timeEndPeriod(uint uPeriod);

        [DllImport("user32.dll")]
        public static extern uint GetClipboardSequenceNumber();

        public static bool IsConsoleOrTerminalWindow(IntPtr hwnd)
        {
            if (hwnd == IntPtr.Zero) return false;
            try
            {
                StringBuilder sb = new StringBuilder(128);
                int len = GetClassName(hwnd, sb, sb.Capacity);
                if (len <= 0) return false;
                string cls = sb.ToString();
                if (cls == "ConsoleWindowClass" ||
                    cls == "CASCADIA_HOSTING_WINDOW_CLASS" ||
                    cls == "mintty" ||
                    cls == "VirtualConsoleClass" ||
                    cls == "PuTTY" ||
                    cls.IndexOf("Terminal", StringComparison.OrdinalIgnoreCase) >= 0)
                {
                    return true;
                }
            }
            catch { }
            return false;
        }

        [DllImport("user32.dll", SetLastError = true)]
        private static extern IntPtr SendMessageTimeout(IntPtr hWnd, uint Msg, IntPtr wParam, IntPtr lParam, uint fuFlags, uint uTimeout, out IntPtr lpdwResult);

        private const uint EM_GETSEL = 0x00B0;
        private const uint SMTO_ABORTIFHUNG = 0x0002;

        public static bool IsLeftMouseDown()
        {
            return (GetAsyncKeyState(VK_LBUTTON) & 0x8000) != 0;
        }

        public static bool IsIBeamCursor()
        {
            CURSORINFO ci = new CURSORINFO();
            ci.cbSize = Marshal.SizeOf(typeof(CURSORINFO));
            if (!GetCursorInfo(ref ci)) return false;
            if ((ci.flags & CURSOR_SHOWING) == 0) return false;
            return ci.hCursor == HCursorIBeam;
        }

        public static int GetCursorShapeCode()
        {
            try
            {
                CURSORINFO ci = new CURSORINFO();
                ci.cbSize = Marshal.SizeOf(typeof(CURSORINFO));
                if (!GetCursorInfo(ref ci)) return 0;
                if ((ci.flags & CURSOR_SHOWING) == 0) return 0;
                IntPtr h = ci.hCursor;
                if (h == HCursorArrow) return 0;
                if (h == HCursorIBeam) return 1;
                if (h == HCursorHand) return 2;
                if (h == HCursorWait || h == HCursorAppStarting) return 3;
                if (h == HCursorCross) return 4;
                if (h == HCursorSizeAll || h == HCursorSizeNWSE || h == HCursorSizeNESW) return 5;
                if (h == HCursorSizeNS) return 6;
                if (h == HCursorSizeWE) return 7;
                if (h == HCursorNo) return 8;
                return 0;
            }
            catch { return 0; }
        }

        public static bool HasActiveSelection()
        {
            // 1. 极速检测传统 Win32 编辑框选中范围（不依赖光标形态）
            try
            {
                IntPtr fg = GetForegroundWindow();
                if (fg != IntPtr.Zero)
                {
                    uint pid;
                    uint tid = GetWindowThreadProcessId(fg, out pid);
                    if (tid != 0)
                    {
                        GUITHREADINFO gti = new GUITHREADINFO();
                        gti.cbSize = Marshal.SizeOf(typeof(GUITHREADINFO));
                        if (GetGUIThreadInfo(tid, ref gti) && gti.hwndFocus != IntPtr.Zero)
                        {
                            IntPtr res;
                            IntPtr ok = SendMessageTimeout(gti.hwndFocus, EM_GETSEL, IntPtr.Zero, IntPtr.Zero, SMTO_ABORTIFHUNG, 30, out res);
                            if (ok != IntPtr.Zero)
                            {
                                long v = res.ToInt64();
                                int start = (int)(v & 0xFFFF);
                                int end = (int)((v >> 16) & 0xFFFF);
                                if (start != end) return true;
                            }
                        }
                    }
                }
            }
            catch { }

            // 2. Windows UI Automation 实时检测浏览器/微信/VS Code/Office/资源管理器等任意应用的文字或文件选中
            try
            {
                AutomationElement focused = AutomationElement.FocusedElement;
                if (focused != null)
                {
                    object patternObj;
                    if (focused.TryGetCurrentPattern(TextPattern.Pattern, out patternObj))
                    {
                        TextPattern tp = patternObj as TextPattern;
                        if (tp != null)
                        {
                            TextPatternRange[] ranges = tp.GetSelection();
                            if (ranges != null)
                            {
                                for (int i = 0; i < ranges.Length; i++)
                                {
                                    if (ranges[i].CompareEndpoints(TextPatternRangeEndpoint.Start, ranges[i], TextPatternRangeEndpoint.End) == 0) continue;
                                    string t = ranges[i].GetText(4);
                                    if (!string.IsNullOrEmpty(t))
                                    {
                                        string clean = t.Replace("\r", "").Replace("\n", "").Replace("\u200B", "").Replace("\uFEFF", "");
                                        if (clean.Length > 0) return true;
                                    }
                                }
                            }
                        }
                    }
                }
            }
            catch { }
            return false;
        }

        public static bool IsFocusedEditableControl()
        {
            try
            {
                AutomationElement focused = AutomationElement.FocusedElement;
                if (focused != null)
                {
                    ControlType ct = focused.Current.ControlType;
                    if (ct == ControlType.Edit || ct == ControlType.Document) return true;
                    object vp;
                    if (focused.TryGetCurrentPattern(ValuePattern.Pattern, out vp)) return true;
                }
            }
            catch { }
            return false;
        }

        public static void SendSmartCopyOrEnter()
        {
            IntPtr fg = GetForegroundWindow();
            // 1. 精确文本选区命中（仅文字高亮选中，不再把列表项/标签页误判为选中）-> 0ms 秒复制
            if (HasActiveSelection())
            {
                SendCombo(new ushort[] { VK_CONTROL }, VK_C);
                return;
            }
            // 2. 终端/CMD 或 任意输入框/有闪烁光标的输入界面且未选中文字 -> 0ms 直接秒回车，绝不盲发 Ctrl+C
            if (IsConsoleOrTerminalWindow(fg) || WindowHasCaret(fg) || IsFocusedEditableControl())
            {
                SendSingleVk(VK_RETURN);
                return;
            }
            // 3. 纯浏览/只读网页兜底（部分网页未暴露 UIA TextPattern）：极速 45ms 检测是否有鼠标拖选文字
            uint seqBefore = GetClipboardSequenceNumber();
            SendCombo(new ushort[] { VK_CONTROL }, VK_C);
            bool copied = false;
            for (int i = 0; i < 3; i++)
            {
                Thread.Sleep(15);
                if (GetClipboardSequenceNumber() != seqBefore)
                {
                    copied = true;
                    break;
                }
            }
            if (!copied)
            {
                SendSingleVk(VK_RETURN);
            }
        }

        public static bool WindowHasCaret(IntPtr hWnd)
        {
            if (hWnd == IntPtr.Zero || !IsWindow(hWnd)) return false;
            uint pid;
            uint tid = GetWindowThreadProcessId(hWnd, out pid);
            if (tid == 0) return false;
            GUITHREADINFO gti = new GUITHREADINFO();
            gti.cbSize = Marshal.SizeOf(typeof(GUITHREADINFO));
            if (!GetGUIThreadInfo(tid, ref gti)) return false;
            return gti.hwndCaret != IntPtr.Zero;
        }

        public static bool IsIgnoredLockWindow(IntPtr hWnd)
        {
            if (hWnd == IntPtr.Zero || !IsWindow(hWnd)) return true;
            try
            {
                StringBuilder cls = new StringBuilder(128);
                GetClassName(hWnd, cls, cls.Capacity);
                string c = cls.ToString();
                if (c == "OimeDirectUIWindow" || c == "OimeVoiceWaveWindow" || c == "DoubaoImeVoiceCopiedTip" ||
                    c == "Shell_TrayWnd" || c == "Shell_SecondaryTrayWnd" || c == "Progman" || c == "WorkerW" ||
                    c.StartsWith("HwndWrapper[DoubaoImeAssist", StringComparison.OrdinalIgnoreCase))
                {
                    return true;
                }
            }
            catch { }
            return false;
        }

        public static string GetWindowTitleShort(IntPtr hWnd)
        {
            if (hWnd == IntPtr.Zero || !IsWindow(hWnd)) return "";
            StringBuilder sb = new StringBuilder(256);
            GetWindowText(hWnd, sb, sb.Capacity);
            string title = sb.ToString().Trim();
            if (title.Length > 18) title = title.Substring(0, 18) + "...";
            return title;
        }

        private static readonly IntPtr HWND_TOPMOST = new IntPtr(-1);
        private static readonly IntPtr HWND_NOTOPMOST = new IntPtr(-2);
        private const uint SWP_NOSIZE = 0x0001;
        private const uint SWP_NOMOVE = 0x0002;
        private const uint SWP_NOACTIVATE = 0x0010;

        [DllImport("user32.dll", SetLastError = true)]
        private static extern bool SetWindowPos(IntPtr hWnd, IntPtr hWndInsertAfter, int X, int Y, int cx, int cy, uint uFlags);

        public static void SetWindowTopMost(IntPtr hWnd, bool topMost)
        {
            if (hWnd == IntPtr.Zero || !IsWindow(hWnd)) return;
            try
            {
                SetWindowPos(hWnd, topMost ? HWND_TOPMOST : HWND_NOTOPMOST, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE);
            }
            catch { }
        }

        private delegate bool EnumWinProc(IntPtr hWnd, IntPtr lParam);

        [DllImport("user32.dll")]
        private static extern bool EnumWindows(EnumWinProc lpEnumFunc, IntPtr lParam);

        [DllImport("user32.dll")]
        private static extern bool IsWindowVisible(IntPtr hWnd);

        [DllImport("user32.dll", CharSet = CharSet.Unicode)]
        private static extern IntPtr FindWindow(string lpClassName, string lpWindowName);

        [DllImport("user32.dll")]
        private static extern bool PostMessage(IntPtr hWnd, uint Msg, IntPtr wParam, IntPtr lParam);

        private const uint WM_LBUTTONDOWN = 0x0201;
        private const uint WM_LBUTTONUP = 0x0202;

        public static bool IsDoubaoVoiceVisible()
        {
            try
            {
                IntPtr wave = FindWindow("OimeVoiceWaveWindow", null);
                return wave != IntPtr.Zero && IsWindowVisible(wave);
            }
            catch { return false; }
        }

        public static bool PostClickDoubaoMic(int holdMs)
        {
            try
            {
                IntPtr bar = IntPtr.Zero;
                RECT barRect = new RECT();
                EnumWindows(delegate(IntPtr h, IntPtr l)
                {
                    if (IsWindowVisible(h))
                    {
                        StringBuilder sb = new StringBuilder(64);
                        GetClassName(h, sb, sb.Capacity);
                        if (sb.ToString() == "OimeDirectUIWindow")
                        {
                            RECT r;
                            if (GetWindowRect(h, out r))
                            {
                                int w = r.right - r.left;
                                int ht = r.bottom - r.top;
                                if (w >= 100 && w <= 320 && ht >= 24 && ht <= 75)
                                {
                                    bar = h;
                                    barRect = r;
                                    return false;
                                }
                            }
                        }
                    }
                    return true;
                }, IntPtr.Zero);

                if (bar == IntPtr.Zero) return false;
                int bw = barRect.right - barRect.left;
                int bh = barRect.bottom - barRect.top;
                int dx = (bw * 52) / 178;
                if (dx < 10) dx = 52;
                int cy = bh / 2;
                IntPtr lp = new IntPtr((cy << 16) | (dx & 0xFFFF));
                PostMessage(bar, WM_LBUTTONDOWN, new IntPtr(1), lp);
                Thread.Sleep(holdMs < 15 ? 15 : holdMs);
                PostMessage(bar, WM_LBUTTONUP, IntPtr.Zero, lp);
                return true;
            }
            catch { return false; }
        }

        public static bool TriggerDoubaoVoiceDirect(bool wantStart)
        {
            return TriggerDoubaoVoiceDirect(wantStart, false);
        }

        public static bool IsDoubaoUiWindow(IntPtr hwnd)
        {
            if (hwnd == IntPtr.Zero) return false;
            try
            {
                StringBuilder sb = new StringBuilder(64);
                GetClassName(hwnd, sb, sb.Capacity);
                string cls = sb.ToString();
                return cls == "OimeDirectUIWindow" || cls == "OimeVoiceWaveWindow" || cls.StartsWith("Oime");
            }
            catch { return false; }
        }

        public static bool TriggerDoubaoVoiceDirect(bool wantStart, bool fastMode)
        {
            try
            {
                if (wantStart && IsDoubaoVoiceVisible()) return true;
                if (!wantStart && !IsDoubaoVoiceVisible()) return true;

                int maxAttempts = wantStart ? 3 : 2;
                int holdMs = fastMode ? 16 : 32;
                int sleepStep = fastMode ? 10 : 15;
                int pollTicks = fastMode ? 7 : 14;
                for (int attempt = 0; attempt < maxAttempts; attempt++)
                {
                    if (wantStart && IsDoubaoVoiceVisible()) return true;
                    if (!wantStart && !IsDoubaoVoiceVisible()) return true;

                    bool posted = PostClickDoubaoMic(holdMs);
                    if (!posted) return false;

                    for (int t = 0; t < pollTicks; t++)
                    {
                        Thread.Sleep(sleepStep);
                        bool visNow = IsDoubaoVoiceVisible();
                        if (wantStart && visNow) return true;
                        if (!wantStart && !visNow) return true;
                    }
                    holdMs = fastMode ? 24 : 38;
                }
                return wantStart ? IsDoubaoVoiceVisible() : !IsDoubaoVoiceVisible();
            }
            catch { return false; }
        }

        public static bool IsCtrlWinPressed()
        {
            return (GetAsyncKeyState(VK_LCONTROL) & 0x8000) != 0 && (GetAsyncKeyState(VK_LWIN) & 0x8000) != 0;
        }

        public static bool FocusWindow(IntPtr targetHwnd)
        {
            if (targetHwnd == IntPtr.Zero || !IsWindow(targetHwnd)) return false;
            IntPtr fg = GetForegroundWindow();
            if (fg == targetHwnd) return true;
            if (IsIconic(targetHwnd))
            {
                ShowWindow(targetHwnd, SW_RESTORE);
            }
            uint curTid = GetCurrentThreadId();
            uint pid1;
            uint fgTid = GetWindowThreadProcessId(fg, out pid1);
            uint pid2;
            uint targetTid = GetWindowThreadProcessId(targetHwnd, out pid2);
            bool a1 = false;
            bool a2 = false;
            try
            {
                if (fgTid != 0 && fgTid != curTid) a1 = AttachThreadInput(curTid, fgTid, true);
                if (targetTid != 0 && targetTid != curTid && targetTid != fgTid) a2 = AttachThreadInput(curTid, targetTid, true);
                BringWindowToTop(targetHwnd);
                SetForegroundWindow(targetHwnd);
            }
            catch { }
            finally
            {
                if (a2) AttachThreadInput(curTid, targetTid, false);
                if (a1) AttachThreadInput(curTid, fgTid, false);
            }
            Thread.Sleep(25);
            return GetForegroundWindow() == targetHwnd;
        }

        private static bool IsExtendedKey(ushort vk)
        {
            return vk == VK_DELETE || vk == VK_LWIN || vk == VK_SNAPSHOT || vk == VK_RMENU || vk == VK_RCONTROL
                || vk == VK_LEFT || vk == VK_RIGHT
                || vk == VK_VOLUME_MUTE || vk == VK_VOLUME_DOWN || vk == VK_VOLUME_UP
                || vk == VK_MEDIA_NEXT_TRACK || vk == VK_MEDIA_PREV_TRACK || vk == VK_MEDIA_PLAY_PAUSE;
        }

        private static INPUT MakeVk(ushort vk, bool keyUp)
        {
            INPUT inp = new INPUT();
            inp.type = INPUT_KEYBOARD;
            inp.u.ki.wVk = vk;
            ushort scan = (ushort)MapVirtualKey(vk, 0);
            if (vk == VK_LCONTROL || vk == VK_RCONTROL) scan = 0x1D;
            else if (vk == VK_LWIN) scan = 0x5B;
            else if (vk == VK_RMENU) scan = 0x38;
            inp.u.ki.wScan = scan;
            uint flags = keyUp ? KEYEVENTF_KEYUP : 0;
            if (IsExtendedKey(vk)) flags |= KEYEVENTF_EXTENDEDKEY;
            inp.u.ki.dwFlags = flags;
            inp.u.ki.time = 0;
            inp.u.ki.dwExtraInfo = IntPtr.Zero;
            return inp;
        }

        private static void SendKeyEvent(ushort vk, bool keyUp)
        {
            INPUT[] arr = new INPUT[] { MakeVk(vk, keyUp) };
            SendInput(1, arr, Marshal.SizeOf(typeof(INPUT)));
        }

        public static void SendRightCtrlHold(bool down)
        {
            SendKeyEvent(VK_RCONTROL, !down);
        }

        private static void SendSingleVk(ushort vk)
        {
            SendKeyEvent(vk, false);
            Thread.Sleep(15);
            SendKeyEvent(vk, true);
        }

        private static void SendCombo(ushort[] modifiers, ushort key)
        {
            for (int i = 0; i < modifiers.Length; i++)
            {
                SendKeyEvent(modifiers[i], false);
                Thread.Sleep(12);
            }
            SendKeyEvent(key, false);
            Thread.Sleep(25);
            SendKeyEvent(key, true);
            Thread.Sleep(12);
            for (int i = modifiers.Length - 1; i >= 0; i--)
            {
                SendKeyEvent(modifiers[i], true);
                Thread.Sleep(10);
            }
        }

        private static void SendVoiceSingleVk(ushort vk)
        {
            SendKeyEvent(vk, false);
            Thread.Sleep(90);
            SendKeyEvent(vk, true);
        }

        public static void SendVoiceCombo(ushort[] modifiers, ushort key)
        {
            for (int i = 0; i < modifiers.Length; i++)
            {
                SendKeyEvent(modifiers[i], false);
                Thread.Sleep(70);
            }
            SendKeyEvent(key, false);
            Thread.Sleep(110);
            SendKeyEvent(key, true);
            Thread.Sleep(60);
            for (int i = modifiers.Length - 1; i >= 0; i--)
            {
                SendKeyEvent(modifiers[i], true);
                Thread.Sleep(40);
            }
        }

        public static void TriggerVoiceImeHotkey(string mode, bool isStart)
        {
            if (string.IsNullOrEmpty(mode) || mode == "none") return;
            if (mode == "sogou_ctrl_shift_v")
            {
                SendVoiceCombo(new ushort[] { VK_LCONTROL, VK_LSHIFT }, VK_V);
            }
            else if (mode == "sogou_ctrl_shift_s")
            {
                SendVoiceCombo(new ushort[] { VK_LCONTROL, VK_LSHIFT }, VK_S);
            }
            else if (mode == "sogou_rctrl")
            {
                SendVoiceSingleVk(VK_RCONTROL);
            }
            else if (mode == "sogou_f4")
            {
                SendVoiceSingleVk(VK_F4);
            }
            else if (mode == "doubao_ralt")
            {
                SendVoiceSingleVk(VK_RMENU);
            }
            else if (mode == "iflytek_f6")
            {
                SendVoiceSingleVk(VK_F6);
            }
            else if (mode == "doubao_ralt_space")
            {
                SendVoiceCombo(new ushort[] { VK_RMENU }, VK_SPACE);
            }
            else if (mode == "doubao_ctrl_win")
            {
                SendVoiceCombo(new ushort[] { VK_LCONTROL }, VK_LWIN);
            }
            else if (mode == "win_h")
            {
                SendVoiceCombo(new ushort[] { VK_LWIN }, VK_H);
            }
        }

        private static INPUT MakeUnicode(char ch, bool keyUp)
        {
            INPUT inp = new INPUT();
            inp.type = INPUT_KEYBOARD;
            inp.u.ki.wVk = 0;
            inp.u.ki.wScan = (ushort)ch;
            inp.u.ki.dwFlags = KEYEVENTF_UNICODE | (keyUp ? KEYEVENTF_KEYUP : 0);
            inp.u.ki.time = 0;
            inp.u.ki.dwExtraInfo = IntPtr.Zero;
            return inp;
        }

        private static void Dispatch(List<INPUT> list)
        {
            if (list.Count == 0) return;
            INPUT[] arr = list.ToArray();
            SendInput((uint)arr.Length, arr, Marshal.SizeOf(typeof(INPUT)));
        }

        public static void ApplyDiff(int deleteCount, string insertText)
        {
            List<INPUT> list = new List<INPUT>();
            for (int i = 0; i < deleteCount; i++)
            {
                list.Add(MakeVk(VK_BACK, false));
                list.Add(MakeVk(VK_BACK, true));
            }
            if (!string.IsNullOrEmpty(insertText))
            {
                for (int i = 0; i < insertText.Length; i++)
                {
                    char c = insertText[i];
                    if (c == '\r') continue;
                    if (c == '\n')
                    {
                        list.Add(MakeVk(VK_RETURN, false));
                        list.Add(MakeVk(VK_RETURN, true));
                    }
                    else if (c == '\t')
                    {
                        list.Add(MakeVk(VK_TAB, false));
                        list.Add(MakeVk(VK_TAB, true));
                    }
                    else
                    {
                        list.Add(MakeUnicode(c, false));
                        list.Add(MakeUnicode(c, true));
                    }
                }
            }
            Dispatch(list);
        }

        public static void SendMouseWheel(int wheelDelta)
        {
            if (wheelDelta == 0) return;
            INPUT inp = new INPUT();
            inp.type = INPUT_MOUSE;
            inp.u.mi.dx = 0;
            inp.u.mi.dy = 0;
            inp.u.mi.mouseData = unchecked((uint)wheelDelta);
            inp.u.mi.dwFlags = MOUSEEVENTF_WHEEL;
            inp.u.mi.time = 0;
            inp.u.mi.dwExtraInfo = IntPtr.Zero;
            INPUT[] arr = new INPUT[] { inp };
            SendInput(1, arr, Marshal.SizeOf(typeof(INPUT)));
        }

        public static void GetNormalizedCursor(out int curX10000, out int curY10000)
        {
            curX10000 = 5000;
            curY10000 = 5000;
            try
            {
                POINT pt = new POINT();
                if (GetCursorPos(out pt))
                {
                    Rectangle b = Screen.PrimaryScreen.Bounds;
                    if (b.Width > 0 && b.Height > 0)
                    {
                        int nx = (int)(((double)(pt.x - b.Left) / b.Width) * 10000.0);
                        int ny = (int)(((double)(pt.y - b.Top) / b.Height) * 10000.0);
                        if (nx < 0) nx = 0; if (nx > 10000) nx = 10000;
                        if (ny < 0) ny = 0; if (ny > 10000) ny = 10000;
                        curX10000 = nx;
                        curY10000 = ny;
                    }
                }
            }
            catch { }
        }

        public static void SendMouseMoveRel(int dx, int dy)
        {
            POINT pt = new POINT();
            if (GetCursorPos(out pt))
            {
                Rectangle b = Screen.PrimaryScreen.Bounds;
                int tx = pt.x + dx;
                int ty = pt.y + dy;
                if (tx < b.Left) tx = b.Left;
                if (tx > b.Right - 1) tx = b.Right - 1;
                if (ty < b.Top) ty = b.Top;
                if (ty > b.Bottom - 1) ty = b.Bottom - 1;
                SetCursorPos(tx, ty);
            }
        }

        public static List<KeyValuePair<long, string>> GetVisibleWindowList(IntPtr selfHwnd)
        {
            List<KeyValuePair<long, string>> list = new List<KeyValuePair<long, string>>();
            try
            {
                EnumWindows(delegate(IntPtr h, IntPtr l)
                {
                    try
                    {
                        if (h == IntPtr.Zero || h == selfHwnd) return true;
                        if (!IsWindowVisible(h)) return true;
                        StringBuilder sb = new StringBuilder(256);
                        GetWindowText(h, sb, sb.Capacity);
                        string title = sb.ToString().Trim();
                        if (string.IsNullOrEmpty(title)) return true;
                        if (title == "Program Manager" || title == "Default IME" || title == "MSCTFIME UI") return true;
                        RECT r;
                        if (!GetWindowRect(h, out r)) return true;
                        int w = r.right - r.left;
                        int hgt = r.bottom - r.top;
                        if (w < 120 || hgt < 80) return true;
                        if (r.right <= 0 || r.bottom <= 0) return true;
                        list.Add(new KeyValuePair<long, string>(h.ToInt64(), title));
                    }
                    catch { }
                    return true;
                }, IntPtr.Zero);
            }
            catch { }
            return list;
        }

        public static bool TryGetWindowRectClamped(IntPtr hWnd, Rectangle screenBounds, out Rectangle winRect)
        {
            winRect = Rectangle.Empty;
            if (hWnd == IntPtr.Zero || !IsWindow(hWnd) || !IsWindowVisible(hWnd)) return false;
            RECT r;
            if (!GetWindowRect(hWnd, out r)) return false;
            int left = Math.Max(screenBounds.Left, r.left);
            int top = Math.Max(screenBounds.Top, r.top);
            int right = Math.Min(screenBounds.Right, r.right);
            int bottom = Math.Min(screenBounds.Bottom, r.bottom);
            int w = right - left;
            int h = bottom - top;
            if (w < 120 || h < 80) return false;
            winRect = new Rectangle(left, top, w, h);
            return true;
        }

        public static void SendMouseMoveAbs(double nx, double ny)
        {
            if (nx < 0.0) nx = 0.0; if (nx > 1.0) nx = 1.0;
            if (ny < 0.0) ny = 0.0; if (ny > 1.0) ny = 1.0;
            Rectangle b = Screen.PrimaryScreen.Bounds;
            int tx = b.Left + (int)Math.Round(nx * (b.Width - 1));
            int ty = b.Top + (int)Math.Round(ny * (b.Height - 1));
            SetCursorPos(tx, ty);
        }

        private static void SendMouseFlag(uint flag)
        {
            INPUT inp = new INPUT();
            inp.type = INPUT_MOUSE;
            inp.u.mi.dwFlags = flag;
            inp.u.mi.dwExtraInfo = IntPtr.Zero;
            SendInput(1, new INPUT[] { inp }, Marshal.SizeOf(typeof(INPUT)));
        }

        public static void SendMouseButton(string btn, string action)
        {
            bool isRight = (btn != null && btn.ToLowerInvariant() == "right");
            uint downFlag = isRight ? MOUSEEVENTF_RIGHTDOWN : MOUSEEVENTF_LEFTDOWN;
            uint upFlag = isRight ? MOUSEEVENTF_RIGHTUP : MOUSEEVENTF_LEFTUP;
            string act = (action ?? "click").ToLowerInvariant();
            if (act == "down") SendMouseFlag(downFlag);
            else if (act == "up") SendMouseFlag(upFlag);
            else if (act == "dblclick")
            {
                SendMouseFlag(downFlag); Thread.Sleep(15); SendMouseFlag(upFlag);
                Thread.Sleep(35);
                SendMouseFlag(downFlag); Thread.Sleep(15); SendMouseFlag(upFlag);
            }
            else
            {
                SendMouseFlag(downFlag); Thread.Sleep(15); SendMouseFlag(upFlag);
            }
        }

        [ComImport, Guid("A95664D2-9614-4F35-A746-DE8DB63617E6"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
        private interface IAudioDevEnum
        {
            int S0();
            int GetDefault(int flow, int role, out IAudioDev dev);
        }

        [ComImport, Guid("D666063F-1587-4E43-81F1-B948E807363F"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
        private interface IAudioDev
        {
            int OpenEndpoint(ref Guid iid, int clsCtx, IntPtr p, [MarshalAs(UnmanagedType.IUnknown)] out object obj);
        }

        [ComImport, Guid("5CDF2C82-841E-4546-9722-0CF74078229A"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
        private interface IAudioVolCtrl
        {
            int S0(); int S1(); int S2(); int S3();
            int SetScalar(float level, ref Guid ctx);
            int S5();
            int GetScalar(out float level);
            int S7(); int S8(); int S9(); int S10();
            int SetMuted([MarshalAs(UnmanagedType.Bool)] bool muted, ref Guid ctx);
            int GetMuted([MarshalAs(UnmanagedType.Bool)] out bool muted);
        }

        private static void SendKeybdEventTap(ushort vk, int holdMs)
        {
            byte scan = (byte)MapVirtualKey(vk, 0);
            uint ext = IsExtendedKey(vk) ? KEYEVENTF_EXTENDEDKEY : 0u;
            keybd_event((byte)vk, scan, ext, UIntPtr.Zero);
            Thread.Sleep(holdMs < 8 ? 8 : holdMs);
            keybd_event((byte)vk, scan, ext | KEYEVENTF_KEYUP, UIntPtr.Zero);
        }

        private static IntPtr cachedFgHwnd = IntPtr.Zero;
        private static int cachedFgTick = 0;
        private static bool cachedFgIsVideo = false;

        private static bool IsForegroundVideoPlayerOrBrowser()
        {
            try
            {
                IntPtr fg = GetForegroundWindow();
                if (fg == IntPtr.Zero) return false;
                int now = Environment.TickCount;
                if (fg == cachedFgHwnd && unchecked(now - cachedFgTick) < 800)
                {
                    return cachedFgIsVideo;
                }
                uint pid = 0;
                GetWindowThreadProcessId(fg, out pid);
                if (pid == 0) return false;
                bool isVid = false;
                using (Process p = Process.GetProcessById((int)pid))
                {
                    string name = (p.ProcessName ?? "").ToLowerInvariant();
                    bool isBrowser = name.Contains("chrome") || name.Contains("msedge") || name.Contains("firefox")
                        || name.Contains("brave") || name.Contains("opera") || name.Contains("360")
                        || name.Contains("qqbrowser");
                    if (isBrowser)
                    {
                        StringBuilder sb = new StringBuilder(256);
                        GetWindowText(fg, sb, sb.Capacity);
                        string title = sb.ToString().ToLowerInvariant();
                        isVid = title.Contains("bilibili") || title.Contains("哔哩哔哩") || title.Contains("youtube")
                            || title.Contains("爱奇艺") || title.Contains("iqiyi") || title.Contains("腾讯视频")
                            || title.Contains("优酷") || title.Contains("youku") || title.Contains("抖音")
                            || title.Contains("douyin") || title.Contains("西瓜视频") || title.Contains("芒果tv")
                            || title.Contains("netflix") || title.Contains("twitch") || title.Contains("plex")
                            || title.Contains("电影") || title.Contains("电视剧") || title.Contains("直播");
                    }
                    else
                    {
                        isVid = name.Contains("potplayer") || name.Contains("vlc")
                            || name.Contains("mpv") || name.Contains("mpc") || name.Contains("bilibili")
                            || name.Contains("iqiyi") || name.Contains("qqlive") || name.Contains("youku")
                            || name.Contains("douyin") || name.Contains("kodi") || name.Contains("wmplayer")
                            || name.Contains("video.ui") || name.Contains("kmplayer") || name.Contains("qqplayer");
                    }
                }
                cachedFgHwnd = fg;
                cachedFgTick = now;
                cachedFgIsVideo = isVid;
                return isVid;
            }
            catch { return false; }
        }

        private static void SendZeroLatencyTap(ushort vk)
        {
            byte scan = (byte)MapVirtualKey(vk, 0);
            uint ext = IsExtendedKey(vk) ? KEYEVENTF_EXTENDEDKEY : 0u;
            keybd_event((byte)vk, scan, ext, UIntPtr.Zero);
            keybd_event((byte)vk, scan, ext | KEYEVENTF_KEYUP, UIntPtr.Zero);
        }

        public static string SendInstantPlayPause()
        {
            if (IsForegroundVideoPlayerOrBrowser())
            {
                SendZeroLatencyTap(VK_SPACE);
                return "极速播放/暂停 (0ms Space)";
            }
            SendSingleVkHold(VK_MEDIA_PLAY_PAUSE, 30);
            return "媒体播放/暂停 (全局Media)";
        }

        private static void SendSingleVkHold(ushort vk, int holdMs)
        {
            SendKeyEvent(vk, false);
            Thread.Sleep(holdMs < 20 ? 20 : holdMs);
            SendKeyEvent(vk, true);
        }

        public static int StepMasterVolumeByOne(int delta)
        {
            int[] roles = new int[] { 0, 1 };
            for (int r = 0; r < roles.Length; r++)
            {
                object rawEnum = null;
                IAudioDev dev = null;
                object rawVol = null;
                try
                {
                    Type t = Type.GetTypeFromCLSID(new Guid("BCDE0395-E52F-467C-8E3D-C4579291692E"));
                    rawEnum = Activator.CreateInstance(t);
                    IAudioDevEnum en = rawEnum as IAudioDevEnum;
                    if (en != null && en.GetDefault(0, roles[r], out dev) == 0 && dev != null)
                    {
                        Guid volIid = new Guid("5CDF2C82-841E-4546-9722-0CF74078229A");
                        if (dev.OpenEndpoint(ref volIid, 23, IntPtr.Zero, out rawVol) == 0 && rawVol != null)
                        {
                            IAudioVolCtrl vc = rawVol as IAudioVolCtrl;
                            if (vc != null)
                            {
                                float cur = 0f;
                                if (vc.GetScalar(out cur) == 0)
                                {
                                    int pct = (int)Math.Round(cur * 100.0f);
                                    int nextPct = pct + delta;
                                    if (nextPct < 0) nextPct = 0;
                                    if (nextPct > 100) nextPct = 100;
                                    Guid ctx = Guid.Empty;
                                    if (delta > 0) vc.SetMuted(false, ref ctx);
                                    vc.SetScalar(nextPct / 100.0f, ref ctx);
                                    return nextPct;
                                }
                            }
                        }
                    }
                }
                catch { }
                finally
                {
                    try { if (rawVol != null) Marshal.ReleaseComObject(rawVol); } catch { }
                    try { if (dev != null) Marshal.ReleaseComObject(dev); } catch { }
                    try { if (rawEnum != null) Marshal.ReleaseComObject(rawEnum); } catch { }
                }
            }
            SendKeybdEventTap(delta > 0 ? VK_VOLUME_UP : VK_VOLUME_DOWN, 30);
            return -1;
        }

        public static int ToggleMasterMute()
        {
            int[] roles = new int[] { 0, 1 };
            for (int r = 0; r < roles.Length; r++)
            {
                object rawEnum = null;
                IAudioDev dev = null;
                object rawVol = null;
                try
                {
                    Type t = Type.GetTypeFromCLSID(new Guid("BCDE0395-E52F-467C-8E3D-C4579291692E"));
                    rawEnum = Activator.CreateInstance(t);
                    IAudioDevEnum en = rawEnum as IAudioDevEnum;
                    if (en != null && en.GetDefault(0, roles[r], out dev) == 0 && dev != null)
                    {
                        Guid volIid = new Guid("5CDF2C82-841E-4546-9722-0CF74078229A");
                        if (dev.OpenEndpoint(ref volIid, 23, IntPtr.Zero, out rawVol) == 0 && rawVol != null)
                        {
                            IAudioVolCtrl vc = rawVol as IAudioVolCtrl;
                            if (vc != null)
                            {
                                bool curMute = false;
                                if (vc.GetMuted(out curMute) == 0)
                                {
                                    bool nextMute = !curMute;
                                    Guid ctx = Guid.Empty;
                                    vc.SetMuted(nextMute, ref ctx);
                                    return nextMute ? 1 : 0;
                                }
                            }
                        }
                    }
                }
                catch { }
                finally
                {
                    try { if (rawVol != null) Marshal.ReleaseComObject(rawVol); } catch { }
                    try { if (dev != null) Marshal.ReleaseComObject(dev); } catch { }
                    try { if (rawEnum != null) Marshal.ReleaseComObject(rawEnum); } catch { }
                }
            }
            SendKeybdEventTap(VK_VOLUME_MUTE, 35);
            return -1;
        }

        public static string SendSpecialKeyWithReport(string code)
        {
            if (string.IsNullOrEmpty(code)) return "";
            string upper = code.ToUpperInvariant();
            if (upper == "ENTER") SendSingleVk(VK_RETURN);
            else if (upper == "BACKSPACE") SendSingleVk(VK_BACK);
            else if (upper == "TAB") SendSingleVk(VK_TAB);
            else if (upper == "ESC") { SendSingleVkHold(VK_ESCAPE, 35); return "已发退出/ESC"; }
            else if (upper == "DELETE") SendSingleVk(VK_DELETE);
            else if (upper == "REFRESH") SendSingleVk(VK_F5);
            else if (upper == "SELECT_ALL") SendCombo(new ushort[] { VK_CONTROL }, VK_A);
            else if (upper == "UNDO") SendCombo(new ushort[] { VK_CONTROL }, VK_Z);
            else if (upper == "COPY") SendCombo(new ushort[] { VK_CONTROL }, VK_C);
            else if (upper == "SMART_COPY_ENTER") SendSmartCopyOrEnter();
            else if (upper == "PASTE") SendCombo(new ushort[] { VK_CONTROL }, VK_V);
            else if (upper == "CUT") SendCombo(new ushort[] { VK_CONTROL }, VK_X);
            else if (upper == "REDO") SendCombo(new ushort[] { VK_CONTROL }, VK_Y);
            else if (upper == "CTRL_ENTER") SendCombo(new ushort[] { VK_CONTROL }, VK_RETURN);
            else if (upper == "ZOOM_IN") SendCombo(new ushort[] { VK_CONTROL }, VK_OEM_PLUS);
            else if (upper == "ZOOM_OUT") SendCombo(new ushort[] { VK_CONTROL }, VK_OEM_MINUS);
            else if (upper == "ZOOM_RESET") SendCombo(new ushort[] { VK_CONTROL }, VK_0);
            else if (upper == "ALT_TAB") SendCombo(new ushort[] { VK_MENU }, VK_TAB);
            else if (upper == "CTRL_TAB") SendCombo(new ushort[] { VK_CONTROL }, VK_TAB);
            else if (upper == "CLOSE_TAB") SendCombo(new ushort[] { VK_CONTROL }, VK_W);
            else if (upper == "SAVE") SendCombo(new ushort[] { VK_CONTROL }, VK_S);
            else if (upper == "SHOW_DESKTOP") SendCombo(new ushort[] { VK_LWIN }, VK_D);
            else if (upper == "SNIP_TOOL") SendCombo(new ushort[] { VK_LWIN, VK_SHIFT }, VK_S);
            else if (upper == "MEDIA_PLAY_PAUSE") { return SendInstantPlayPause(); }
            else if (upper == "MEDIA_NEXT") { SendSingleVkHold(VK_MEDIA_NEXT_TRACK, 30); return "下一首/下集"; }
            else if (upper == "MEDIA_PREV") { SendSingleVkHold(VK_MEDIA_PREV_TRACK, 30); return "上一首/上集"; }
            else if (upper == "VOL_UP") { SendKeybdEventTap(VK_VOLUME_UP, 30); return "系统音量+"; }
            else if (upper == "VOL_DOWN") { SendKeybdEventTap(VK_VOLUME_DOWN, 30); return "系统音量-"; }
            else if (upper == "VOL_MUTE")
            {
                int m = ToggleMasterMute();
                return m == 1 ? "已静音" : (m == 0 ? "已取消静音" : "已切换静音");
            }
            else if (upper == "VOL_UP_1")
            {
                int v = StepMasterVolumeByOne(1);
                return v >= 0 ? ("音量 -> " + v + "%") : "音量 +1";
            }
            else if (upper == "VOL_DOWN_1")
            {
                int v = StepMasterVolumeByOne(-1);
                return v >= 0 ? ("音量 -> " + v + "%") : "音量 -1";
            }
            else if (upper == "SPACE") { SendSingleVkHold(VK_SPACE, 35); return "已发空格暂停/播放"; }
            else if (upper == "KEY_F") { SendSingleVkHold(VK_F, 35); return "已发全屏切换 (F)"; }
            else if (upper == "VIDEO_REWIND_10")
            {
                SendKeybdEventTap(VK_LEFT, 35);
                Thread.Sleep(140);
                SendKeybdEventTap(VK_LEFT, 35);
                return "已倒退10秒 (←×2)";
            }
            else if (upper == "VIDEO_FORWARD_10")
            {
                SendKeybdEventTap(VK_RIGHT, 35);
                Thread.Sleep(140);
                SendKeybdEventTap(VK_RIGHT, 35);
                return "已快进10秒 (→×2)";
            }
            else if (upper == "VIDEO_REWIND_15")
            {
                SendKeybdEventTap(VK_LEFT, 35); Thread.Sleep(140);
                SendKeybdEventTap(VK_LEFT, 35); Thread.Sleep(140);
                SendKeybdEventTap(VK_LEFT, 35);
                return "已倒退15秒 (←×3)";
            }
            else if (upper == "VIDEO_FORWARD_15")
            {
                SendKeybdEventTap(VK_RIGHT, 35); Thread.Sleep(140);
                SendKeybdEventTap(VK_RIGHT, 35); Thread.Sleep(140);
                SendKeybdEventTap(VK_RIGHT, 35);
                return "已快进15秒 (→×3)";
            }
            else if (upper == "VIDEO_REWIND_5") { SendKeybdEventTap(VK_LEFT, 35); return "已倒退5秒 (←)"; }
            else if (upper == "VIDEO_FORWARD_5") { SendKeybdEventTap(VK_RIGHT, 35); return "已快进5秒 (→)"; }
            else if (upper == "BOSS_KEY") { ToggleMasterMute(); SendCombo(new ushort[] { VK_LWIN }, VK_D); return "老板键"; }
            return "";
        }

        public static void SendSpecialKey(string code)
        {
            SendSpecialKeyWithReport(code);
        }

        [StructLayout(LayoutKind.Sequential)]
        private struct MEMORYSTATUSEX
        {
            public uint dwLength;
            public uint dwMemoryLoad;
            public ulong ullTotalPhys;
            public ulong ullAvailPhys;
            public ulong ullTotalPageFile;
            public ulong ullAvailPageFile;
            public ulong ullTotalVirtual;
            public ulong ullAvailVirtual;
            public ulong ullAvailExtendedVirtual;
        }

        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern bool GlobalMemoryStatusEx(ref MEMORYSTATUSEX lpBuffer);

        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern bool GetSystemTimes(out long lpIdleTime, out long lpKernelTime, out long lpUserTime);

        public static int GetRamPercent()
        {
            try
            {
                MEMORYSTATUSEX ms = new MEMORYSTATUSEX();
                ms.dwLength = (uint)Marshal.SizeOf(typeof(MEMORYSTATUSEX));
                if (GlobalMemoryStatusEx(ref ms)) return (int)ms.dwMemoryLoad;
            }
            catch { }
            return 0;
        }

        private static long prevIdle = 0;
        private static long prevKernel = 0;
        private static long prevUser = 0;
        public static int GetCpuPercent()
        {
            try
            {
                long idle, kernel, user;
                if (!GetSystemTimes(out idle, out kernel, out user)) return 0;
                long dIdle = idle - prevIdle;
                long dKernel = kernel - prevKernel;
                long dUser = user - prevUser;
                prevIdle = idle; prevKernel = kernel; prevUser = user;
                long total = dKernel + dUser;
                if (total <= 0) return 0;
                int pct = (int)((total - dIdle) * 100L / total);
                if (pct < 0) pct = 0;
                if (pct > 100) pct = 100;
                return pct;
            }
            catch { return 0; }
        }
    }


    internal sealed class VirtualMicPlayer : IDisposable
    {
        private const uint CALLBACK_NULL = 0x00000000;
        private const uint WHDR_DONE = 0x00000001;
        private const int SLOT_COUNT = 256;

        [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
        private struct WAVEOUTCAPS
        {
            public ushort wMid;
            public ushort wPid;
            public uint vDriverVersion;
            [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 32)]
            public string szPname;
            public uint dwFormats;
            public ushort wChannels;
            public ushort wReserved1;
            public uint dwSupport;
        }

        [StructLayout(LayoutKind.Sequential)]
        private struct WAVEFORMATEX
        {
            public ushort wFormatTag;
            public ushort nChannels;
            public uint nSamplesPerSec;
            public uint nAvgBytesPerSec;
            public ushort nBlockAlign;
            public ushort wBitsPerSample;
            public ushort cbSize;
        }

        [StructLayout(LayoutKind.Sequential)]
        private struct WAVEHDR
        {
            public IntPtr lpData;
            public uint dwBufferLength;
            public uint dwBytesRecorded;
            public IntPtr dwUser;
            public uint dwFlags;
            public uint dwLoops;
            public IntPtr lpNext;
            public IntPtr reserved;
        }

        [DllImport("winmm.dll")]
        private static extern uint waveOutGetNumDevs();

        [DllImport("winmm.dll", CharSet = CharSet.Unicode)]
        private static extern uint waveOutGetDevCaps(IntPtr uDeviceID, out WAVEOUTCAPS pwoc, uint cbwoc);

        [DllImport("winmm.dll")]
        private static extern uint waveOutOpen(out IntPtr phwo, uint uDeviceID, ref WAVEFORMATEX pwfx, IntPtr dwCallback, IntPtr dwInstance, uint fdwOpen);

        [DllImport("winmm.dll")]
        private static extern uint waveOutPrepareHeader(IntPtr hwo, IntPtr pwh, uint cbwh);

        [DllImport("winmm.dll")]
        private static extern uint waveOutUnprepareHeader(IntPtr hwo, IntPtr pwh, uint cbwh);

        [DllImport("winmm.dll")]
        private static extern uint waveOutWrite(IntPtr hwo, IntPtr pwh, uint cbwh);

        [DllImport("winmm.dll")]
        private static extern uint waveOutReset(IntPtr hwo);

        [DllImport("winmm.dll")]
        private static extern uint waveOutClose(IntPtr hwo);

        private sealed class WaveSlot
        {
            public byte[] Buffer;
            public GCHandle BufHandle;
            public IntPtr HdrPtr;
            public bool InUse;
        }

        private IntPtr hWaveOut = IntPtr.Zero;
        private readonly object waveLock = new object();
        private readonly WaveSlot[] slots = new WaveSlot[SLOT_COUNT];
        private int nextSlot = 0;
        private bool disposed = false;
        private readonly int hdrSize = Marshal.SizeOf(typeof(WAVEHDR));
        private int openSampleRate = 16000;
        private byte[] preRollRing = new byte[192000];
        private int preRollWritePos = 0;
        private int preRollFilled = 0;

        // Real-time DSP voice optimizer state (for Lenovo A278t / legacy phone mics)
        private float hpPrevX = 0f;
        private float hpPrevY = 0f;
        private float agcGain = 1.6f;
        private float gateGain = 1.0f;
        private int silenceFrames = 0;

        public static int FindVirtualCableDeviceId(out string deviceName)
        {
            deviceName = "";
            try
            {
                uint count = waveOutGetNumDevs();
                int fallbackIdx = -1;
                string fallbackName = "";
                for (uint i = 0; i < count; i++)
                {
                    WAVEOUTCAPS caps;
                    if (waveOutGetDevCaps(new IntPtr((int)i), out caps, (uint)Marshal.SizeOf(typeof(WAVEOUTCAPS))) == 0)
                    {
                        string name = caps.szPname ?? "";
                        if (name.IndexOf("CABLE Input", StringComparison.OrdinalIgnoreCase) >= 0)
                        {
                            deviceName = name;
                            return (int)i;
                        }
                        if (fallbackIdx < 0 &&
                            (name.IndexOf("VB-Audio", StringComparison.OrdinalIgnoreCase) >= 0 ||
                             name.IndexOf("Virtual Cable", StringComparison.OrdinalIgnoreCase) >= 0))
                        {
                            fallbackIdx = (int)i;
                            fallbackName = name;
                        }
                    }
                }
                if (fallbackIdx >= 0)
                {
                    deviceName = fallbackName;
                    return fallbackIdx;
                }
            }
            catch { }
            return -1;
        }

        public bool Open(int deviceId, int sampleRate)
        {
            Close();
            if (deviceId < 0) return false;
            if (sampleRate < 8000 || sampleRate > 48000) sampleRate = 16000;
            WAVEFORMATEX fmt = new WAVEFORMATEX();
            fmt.wFormatTag = 1;
            fmt.nChannels = 1;
            fmt.nSamplesPerSec = (uint)sampleRate;
            fmt.wBitsPerSample = 16;
            fmt.nBlockAlign = 2;
            fmt.nAvgBytesPerSec = (uint)(sampleRate * 2);
            fmt.cbSize = 0;

            IntPtr handle;
            uint res = waveOutOpen(out handle, (uint)deviceId, ref fmt, IntPtr.Zero, IntPtr.Zero, CALLBACK_NULL);
            if (res != 0 || handle == IntPtr.Zero) return false;
            lock (waveLock)
            {
                hWaveOut = handle;
                disposed = false;
                openSampleRate = sampleRate;
                int ringBytes = sampleRate * 2 * 6; // 6.00 seconds max 16-bit mono PCM
                if (ringBytes < 16000) ringBytes = 16000;
                preRollRing = new byte[ringBytes];
                preRollWritePos = 0;
                preRollFilled = 0;
            }
            hpPrevX = 0f;
            hpPrevY = 0f;
            agcGain = 1.6f;
            gateGain = 1.0f;
            silenceFrames = 0;
            return true;
        }

        private void OptimizeVoicePcmInPlace(byte[] data, int count)
        {
            int samples = count / 2;
            if (samples <= 0) return;

            double sumSq = 0.0;
            float[] fbuf = new float[samples];
            const float hpAlpha = 0.96f;
            for (int i = 0; i < samples; i++)
            {
                short s = (short)((data[i * 2] & 0xFF) | (data[i * 2 + 1] << 8));
                float x = (float)s;
                float y = hpAlpha * (hpPrevY + x - hpPrevX);
                hpPrevX = x;
                hpPrevY = y;
                fbuf[i] = y;
                sumSq += (double)y * (double)y;
            }
            float rms = (float)Math.Sqrt(sumSq / samples);

            if (rms < 150f)
            {
                silenceFrames++;
                if (silenceFrames > 5)
                {
                    gateGain = gateGain * 0.72f + 0.06f * 0.28f;
                }
            }
            else
            {
                silenceFrames = 0;
                gateGain = gateGain * 0.40f + 1.0f * 0.60f;
                float desired = 5200f / Math.Max(rms, 300f);
                if (desired < 0.65f) desired = 0.65f;
                if (desired > 3.6f) desired = 3.6f;
                float rate = (desired < agcGain) ? 0.35f : 0.14f;
                agcGain = agcGain + (desired - agcGain) * rate;
            }

            float totalGain = agcGain * gateGain;
            for (int i = 0; i < samples; i++)
            {
                float v = fbuf[i] * totalGain;
                if (v > 24000f)
                {
                    v = 24000f + (v - 24000f) * 0.25f;
                    if (v > 32000f) v = 32000f;
                }
                else if (v < -24000f)
                {
                    v = -24000f + (v + 24000f) * 0.25f;
                    if (v < -32000f) v = -32000f;
                }
                int iv = (int)v;
                data[i * 2] = (byte)(iv & 0xFF);
                data[i * 2 + 1] = (byte)((iv >> 8) & 0xFF);
            }
        }

        private void AppendPreRollLocked(byte[] data, int count)
        {
            if (preRollRing == null || preRollRing.Length == 0 || count <= 0) return;
            int cap = preRollRing.Length;
            int offset = 0;
            int rem = count;
            if (rem >= cap)
            {
                offset = count - cap;
                rem = cap;
            }
            while (rem > 0)
            {
                int chunk = Math.Min(rem, cap - preRollWritePos);
                Buffer.BlockCopy(data, offset, preRollRing, preRollWritePos, chunk);
                preRollWritePos = (preRollWritePos + chunk) % cap;
                offset += chunk;
                rem -= chunk;
                preRollFilled = Math.Min(cap, preRollFilled + chunk);
            }
        }

        public void ResetWaveQueue()
        {
            lock (waveLock)
            {
                if (hWaveOut == IntPtr.Zero) return;
                try { waveOutReset(hWaveOut); } catch { }
                for (int i = 0; i < SLOT_COUNT; i++)
                {
                    WaveSlot s = slots[i];
                    if (s != null && s.InUse && s.HdrPtr != IntPtr.Zero)
                    {
                        try { waveOutUnprepareHeader(hWaveOut, s.HdrPtr, (uint)hdrSize); } catch { }
                        s.InUse = false;
                    }
                }
            }
        }

        public int FlushPreRoll(int seconds)
        {
            if (seconds <= 0) return 0;
            if (seconds > 5) seconds = 5;
            lock (waveLock)
            {
                if (hWaveOut == IntPtr.Zero || preRollRing == null || preRollFilled <= 0) return 0;
                int cap = preRollRing.Length;
                int wantBytes = openSampleRate * 2 * seconds + (openSampleRate * 9 / 10); // requested sec + 450ms wakeup window
                int total = Math.Min(preRollFilled, wantBytes);
                byte[] snap = new byte[total];
                int start = (preRollWritePos - total + cap) % cap;
                int firstPart = Math.Min(total, cap - start);
                Buffer.BlockCopy(preRollRing, start, snap, 0, firstPart);
                if (total > firstPart)
                {
                    Buffer.BlockCopy(preRollRing, 0, snap, firstPart, total - firstPart);
                }

                // Smart leading-silence trimmer: skip dead silence at the start of the 1~5s buffer
                // so Doubao immediately hears speech instead of waiting through seconds of silence!
                int frameBytes = Math.Max(320, (openSampleRate * 2) / 25); // 40ms frame
                if ((frameBytes & 1) != 0) frameBytes++;
                int firstSpeechPos = -1;
                for (int off = 0; off + frameBytes <= total; off += frameBytes)
                {
                    double sumSq = 0.0;
                    int samples = frameBytes / 2;
                    for (int sIdx = 0; sIdx < samples; sIdx++)
                    {
                        short sv = (short)((snap[off + sIdx * 2] & 0xFF) | (snap[off + sIdx * 2 + 1] << 8));
                        sumSq += (double)sv * (double)sv;
                    }
                    double rms = Math.Sqrt(sumSq / samples);
                    if (rms >= 320.0)
                    {
                        firstSpeechPos = off;
                        break;
                    }
                }
                if (firstSpeechPos < 0)
                {
                    // Entire pre-roll buffer was silent -> skip flushing to keep 0ms live latency!
                    return 0;
                }
                // Keep 160ms natural lead-in padding before first speech frame
                int padBytes = frameBytes * 4;
                int trimOffset = Math.Max(0, firstSpeechPos - padBytes);
                if ((trimOffset & 1) != 0) trimOffset--;
                int playTotal = total - trimOffset;
                if (playTotal <= 0) return 0;
                if (trimOffset > 0)
                {
                    byte[] trimmed = new byte[playTotal];
                    Buffer.BlockCopy(snap, trimOffset, trimmed, 0, playTotal);
                    snap = trimmed;
                    total = playTotal;
                }

                try { waveOutReset(hWaveOut); } catch { }
                for (int i = 0; i < SLOT_COUNT; i++)
                {
                    WaveSlot s = slots[i];
                    if (s != null && s.InUse && s.HdrPtr != IntPtr.Zero)
                    {
                        try { waveOutUnprepareHeader(hWaveOut, s.HdrPtr, (uint)hdrSize); } catch { }
                        s.InUse = false;
                    }
                }

                int pos = 0;
                while (pos < total)
                {
                    int len = Math.Min(8192, total - pos);
                    byte[] chunk = new byte[len];
                    Buffer.BlockCopy(snap, pos, chunk, 0, len);
                    WritePcmRawLocked(chunk, len);
                    pos += len;
                }
                return (total * 1000) / Math.Max(1, openSampleRate * 2);
            }
        }

        public void WritePcm(byte[] data, int count)
        {
            if (data == null || count <= 0) return;
            OptimizeVoicePcmInPlace(data, count);
            lock (waveLock)
            {
                if (hWaveOut == IntPtr.Zero) return;
                AppendPreRollLocked(data, count);
                WritePcmRawLocked(data, count);
            }
        }

        private void WritePcmRawLocked(byte[] data, int count)
        {
            if (hWaveOut == IntPtr.Zero || data == null || count <= 0) return;

            for (int i = 0; i < SLOT_COUNT; i++)
            {
                WaveSlot s = slots[i];
                if (s != null && s.InUse && s.HdrPtr != IntPtr.Zero)
                {
                    WAVEHDR hdr = (WAVEHDR)Marshal.PtrToStructure(s.HdrPtr, typeof(WAVEHDR));
                    if ((hdr.dwFlags & WHDR_DONE) != 0)
                    {
                        waveOutUnprepareHeader(hWaveOut, s.HdrPtr, (uint)hdrSize);
                        s.InUse = false;
                    }
                }
            }

            int chosen = -1;
            for (int attempt = 0; attempt < 6 && chosen < 0; attempt++)
            {
                for (int k = 0; k < SLOT_COUNT; k++)
                {
                    int idx = (nextSlot + k) % SLOT_COUNT;
                    if (slots[idx] == null || !slots[idx].InUse)
                    {
                        chosen = idx;
                        nextSlot = (idx + 1) % SLOT_COUNT;
                        break;
                    }
                }
                if (chosen < 0)
                {
                    Thread.Sleep(8);
                    for (int i = 0; i < SLOT_COUNT; i++)
                    {
                        WaveSlot s = slots[i];
                        if (s != null && s.InUse && s.HdrPtr != IntPtr.Zero)
                        {
                            WAVEHDR hdr = (WAVEHDR)Marshal.PtrToStructure(s.HdrPtr, typeof(WAVEHDR));
                            if ((hdr.dwFlags & WHDR_DONE) != 0)
                            {
                                waveOutUnprepareHeader(hWaveOut, s.HdrPtr, (uint)hdrSize);
                                s.InUse = false;
                            }
                        }
                    }
                }
            }
            if (chosen < 0) return;

            WaveSlot slot = slots[chosen];
            if (slot == null)
            {
                slot = new WaveSlot();
                slot.HdrPtr = Marshal.AllocHGlobal(hdrSize);
                slots[chosen] = slot;
            }
            if (slot.Buffer == null || slot.Buffer.Length < count)
            {
                if (slot.BufHandle.IsAllocated) slot.BufHandle.Free();
                slot.Buffer = new byte[Math.Max(count, 4096)];
                slot.BufHandle = GCHandle.Alloc(slot.Buffer, GCHandleType.Pinned);
            }
            Buffer.BlockCopy(data, 0, slot.Buffer, 0, count);

            WAVEHDR wh = new WAVEHDR();
            wh.lpData = slot.BufHandle.AddrOfPinnedObject();
            wh.dwBufferLength = (uint)count;
            wh.dwFlags = 0;
            Marshal.StructureToPtr(wh, slot.HdrPtr, false);

            if (waveOutPrepareHeader(hWaveOut, slot.HdrPtr, (uint)hdrSize) == 0)
            {
                if (waveOutWrite(hWaveOut, slot.HdrPtr, (uint)hdrSize) == 0)
                {
                    slot.InUse = true;
                }
                else
                {
                    waveOutUnprepareHeader(hWaveOut, slot.HdrPtr, (uint)hdrSize);
                }
            }
        }

        public void Close()
        {
            lock (waveLock)
            {
                IntPtr h = hWaveOut;
                hWaveOut = IntPtr.Zero;
                if (h != IntPtr.Zero)
                {
                    try { waveOutReset(h); } catch { }
                }
                for (int i = 0; i < SLOT_COUNT; i++)
                {
                    WaveSlot s = slots[i];
                    if (s != null)
                    {
                        if (h != IntPtr.Zero && s.InUse && s.HdrPtr != IntPtr.Zero)
                        {
                            try { waveOutUnprepareHeader(h, s.HdrPtr, (uint)hdrSize); } catch { }
                        }
                        s.InUse = false;
                        if (s.HdrPtr != IntPtr.Zero)
                        {
                            try { Marshal.FreeHGlobal(s.HdrPtr); } catch { }
                            s.HdrPtr = IntPtr.Zero;
                        }
                        if (s.BufHandle.IsAllocated)
                        {
                            try { s.BufHandle.Free(); } catch { }
                        }
                        slots[i] = null;
                    }
                }
                if (h != IntPtr.Zero)
                {
                    try { waveOutClose(h); } catch { }
                }
            }
        }

        public void Dispose()
        {
            if (!disposed)
            {
                disposed = true;
                Close();
            }
        }
    }

    internal class MainForm : Form
    {
        private const int CURRENT_VERSION_CODE = 113;
        private const string CURRENT_VERSION_NAME = "4.0.13";
        private const int DEFAULT_TCP_PORT = 8099;
        private const int STREAM_TCP_PORT = 8100;
        private const int MIC_TCP_PORT = 8101;
        private const int UDP_DISCOVERY_PORT = 18921;
        private const string RUN_REG_PATH = @"Software\Microsoft\Windows\CurrentVersion\Run";
        private const string RUN_REG_NAME = "PocketHubInput";
        private const string VERSION_JSON_MIRROR = "https://gh-proxy.com/https://github.com/cc1106065-ops/pocket-hub/releases/latest/download/version.json";
        private const string VERSION_JSON_DIRECT = "https://github.com/cc1106065-ops/pocket-hub/releases/latest/download/version.json";
        private const string LEGACY_VERSION_JSON_MIRROR = "https://gh-proxy.com/https://github.com/cc1106065-ops/pocket-hub/releases/latest/download/retro_version.json";
        private const string LEGACY_VERSION_JSON_MIRROR2 = "https://ghfast.top/https://github.com/cc1106065-ops/pocket-hub/releases/latest/download/retro_version.json";
        private const string LEGACY_VERSION_JSON_DIRECT = "https://github.com/cc1106065-ops/pocket-hub/releases/latest/download/retro_version.json";

        private readonly string configPath;
        private readonly bool startMinimized;

        private Label lblStatus;
        private Label lblLock;
        private Button btnPause;
        private Button btnUpdate;
        private Button btnVirtualMic;
        private Label lblVoiceHotkey;
        private ComboBox cmbVoiceHotkey;
        private CheckBox chkKeepMicHot;
        private volatile bool keepMicHot = true;
        private Label lblPreRoll;
        private ComboBox cmbPreRoll;
        private volatile int preRollSeconds = 1;
        private CheckBox chkBgNoSteal;
        private volatile bool bgInputNoSteal = true;
        private Button btnAdminElevate;
        private IntPtr pinnedViewHwnd = IntPtr.Zero;
        private static readonly string[] PREROLL_LABELS = new string[]
        {
            "关闭补录 (0秒)",
            "补录前 1 秒 (推荐)",
            "补录前 2 秒",
            "补录前 3 秒",
            "补录前 4 秒",
            "补录前 5 秒"
        };
        private volatile bool installingVbCable = false;
        private volatile bool phoneTriggeredImeHotkey = false;
        private volatile VirtualMicPlayer activeMicPlayer = null;
        private volatile bool voiceCtrlWinActive = false;
        private volatile bool rctrlHeldByPhone = false;
        private volatile int lastFlushedPreRollMs = 0;
        private IntPtr lastVoiceBoundHwnd = IntPtr.Zero;
        private volatile bool rebindingDoubaoVoice = false;
        private volatile bool voiceSessionWanted = false;
        private volatile int lastDoubaoActiveTick = 0;
        private volatile int lastHandoffStartTick = 0;
        private volatile int lastMouseClickTick = 0;
        private volatile int handoffGeneration = 0;
        private IntPtr pendingHandoffHwnd = IntPtr.Zero;
        private readonly object handoffQueueLock = new object();
        private string voiceHotkeyMode = "sogou_ctrl_shift_v";
        private const string APP_REG_PATH = @"Software\PocketHubInput";
        private static readonly string[] VOICE_HOTKEY_KEYS = new string[]
        {
            "sogou_ctrl_shift_v",
            "sogou_ctrl_shift_s",
            "sogou_rctrl",
            "sogou_f4",
            "iflytek_f6",
            "win_h",
            "doubao_ralt",
            "none"
        };
        private static readonly string[] VOICE_HOTKEY_LABELS = new string[]
        {
            "搜狗输入法 · Ctrl+Shift+V (推荐)",
            "搜狗输入法 · Ctrl+Shift+S",
            "搜狗输入法 · 右Ctrl",
            "搜狗输入法 · F4",
            "讯飞输入法 · F6 (连续语音)",
            "Windows 系统 · Win + H",
            "豆包输入法 · 直触模式 (旧版兼容)",
            "关闭自动快捷键 (仅虚拟麦克风)"
        };
        private static bool IsDoubaoMode(string mode)
        {
            return mode != null && mode.StartsWith("doubao_");
        }
        private CheckBox chkLockInput;
        private CheckBox chkAutoStart;
        private CheckBox chkTopMost;
        private TextBox txtPreview;
        private NotifyIcon trayIcon;

        private sealed class PhoneSession
        {
            public readonly string Ip;
            public readonly int Port;
            public TcpClient Client;
            public StreamWriter Writer;
            public readonly object WriteLock = new object();
            private readonly object sendQueueLock = new object();
            private readonly Queue<string> sendQueue = new Queue<string>(64);
            private readonly AutoResetEvent sendSignal = new AutoResetEvent(false);
            private volatile bool senderStarted = false;
            public volatile bool StreamActive = false;
            public volatile string StreamMode = "fast";
            public volatile int StreamFps = 30;
            public volatile int StreamJpegQ = 0;
            public volatile bool PadTouchActive = false;
            public volatile bool Alive = true;

            public readonly object StreamFrameLock = new object();
            public readonly AutoResetEvent StreamSignal = new AutoResetEvent(false);
            public byte[] PendingFrame = null;
            public int PendingLen = 0;
            public int PendingW = 0;
            public int PendingH = 0;
            public int PendingEncX = 0;
            public int PendingEncY = 0;
            public long PendingSeq = 0;
            public volatile bool StreamSenderRunning = false;
            public TcpClient StreamClient = null;

            public PhoneSession(string ip, int port)
            {
                Ip = ip;
                Port = port;
            }

            public void StartAsyncSender()
            {
                if (senderStarted) return;
                senderStarted = true;
                Thread t = new Thread(SendLoopWorker);
                t.IsBackground = true;
                t.Start();
            }

            private void SendLoopWorker()
            {
                try
                {
                    while (Alive)
                    {
                        string next = null;
                        lock (sendQueueLock)
                        {
                            if (sendQueue.Count > 0) next = sendQueue.Dequeue();
                        }
                        if (next == null)
                        {
                            sendSignal.WaitOne(250);
                            continue;
                        }
                        try
                        {
                            StreamWriter w = Writer;
                            if (w != null && Alive)
                            {
                                w.WriteLine(next);
                            }
                        }
                        catch
                        {
                            Alive = false;
                            break;
                        }
                    }
                }
                catch { }
            }

            public bool TrySendLine(string line)
            {
                if (!Alive || string.IsNullOrEmpty(line)) return false;
                try
                {
                    lock (sendQueueLock)
                    {
                        if (!Alive) return false;
                        if (sendQueue.Count >= 64)
                        {
                            sendQueue.Dequeue();
                        }
                        sendQueue.Enqueue(line);
                    }
                    sendSignal.Set();
                    return true;
                }
                catch { }
                return false;
            }

            public void PushStreamFrame(byte[] buf, int len, int w, int h, int encX, int encY, long seq)
            {
                lock (StreamFrameLock)
                {
                    if (seq > PendingSeq)
                    {
                        PendingFrame = buf;
                        PendingLen = len;
                        PendingW = w;
                        PendingH = h;
                        PendingEncX = encX;
                        PendingEncY = encY;
                        PendingSeq = seq;
                        try { StreamSignal.Set(); } catch { }
                    }
                }
            }

            public void CloseAll()
            {
                Alive = false;
                StreamActive = false;
                PadTouchActive = false;
                try { sendSignal.Set(); } catch { }
                try { StreamSignal.Set(); } catch { }
                lock (WriteLock)
                {
                    Writer = null;
                    if (Client != null)
                    {
                        try { Client.Close(); } catch { }
                        Client = null;
                    }
                }
                TcpClient sc = StreamClient;
                StreamClient = null;
                if (sc != null)
                {
                    try { sc.Close(); } catch { }
                }
            }
        }

        private volatile bool appRunning = true;
        private volatile bool syncPaused = false;
        private volatile bool lockInputEnabled = true;
        private volatile bool autoFocusUnderCursor = true;
        private int lastHoverActivateTick = 0;
        private int lastSilentLockGuardTick = 0;
        private volatile int lastTypingTick = 0;
        private volatile int lastTouchMoveTick = 0;
        private volatile int lastUserBrowseTick = 0;
        private IntPtr selfHwnd = IntPtr.Zero;
        private IntPtr lockedHwnd = IntPtr.Zero;
        private string lockedTitle = "";
        private readonly object lockTargetSync = new object();
        private readonly object win32InputLock = new object();

        private readonly object sessionsLock = new object();
        private readonly Dictionary<string, PhoneSession> phoneSessions = new Dictionary<string, PhoneSession>();
        private readonly HashSet<string> connectingIps = new HashSet<string>();
        private readonly List<string> knownIps = new List<string>();
        private volatile int lastKnownSelState = -1;
        private readonly object profileSyncLock = new object();
        private long savedProfileUpdatedAt = 0;
        private string savedProfileRaw = "";
        private string ProfileSyncFilePath()
        {
            string dir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "PocketHubInput");
            if (!Directory.Exists(dir)) Directory.CreateDirectory(dir);
            return Path.Combine(dir, "sync_profile.dat");
        }
        private void LoadSavedProfileSync()
        {
            try
            {
                lock (profileSyncLock)
                {
                    string p = ProfileSyncFilePath();
                    if (!File.Exists(p)) return;
                    string[] lines = File.ReadAllLines(p, Encoding.UTF8);
                    if (lines.Length >= 2)
                    {
                        long ts;
                        if (long.TryParse(lines[0].Trim(), out ts))
                        {
                            savedProfileUpdatedAt = ts;
                            savedProfileRaw = lines[1].Trim();
                        }
                    }
                }
            }
            catch { }
        }
        private void SaveProfileSync(long ts, string rawB64, bool force)
        {
            try
            {
                lock (profileSyncLock)
                {
                    if (!force && ts <= savedProfileUpdatedAt) return;
                    savedProfileUpdatedAt = ts;
                    savedProfileRaw = rawB64;
                    File.WriteAllLines(ProfileSyncFilePath(), new string[] { ts.ToString(), rawB64 }, Encoding.UTF8);
                }
            }
            catch { }
        }
        private bool forceExit = false;
        private volatile bool pcMicAutoActive = false;
        private volatile bool phoneMicManualActive = false;
        private volatile bool liveMicStreaming = false;
        private volatile string liveMicAppName = "";
        private TcpClient activeMicTcp = null;
        private readonly object micTcpLock = new object();
        private bool warnedNoVbCable = false;

        public MainForm(bool trayMode)
        {
            startMinimized = trayMode;
            string exeDir = Path.GetDirectoryName(Application.ExecutablePath);
            configPath = Path.Combine(exeDir ?? ".", "pockethub_pc_input.cfg");

            InitUi();
            InitTray();
            LoadConfigAndAutoStart();

            if (startMinimized)
            {
                this.WindowState = FormWindowState.Minimized;
                this.ShowInTaskbar = false;
                this.Opacity = 0;
            }
        }

        protected override void OnHandleCreated(EventArgs e)
        {
            base.OnHandleCreated(e);
            selfHwnd = this.Handle;
            StartBackgroundWorkers();
        }

        protected override void OnShown(EventArgs e)
        {
            base.OnShown(e);
            if (startMinimized)
            {
                this.Hide();
                this.Opacity = 1;
                this.ShowInTaskbar = true;
            }
        }

        private void InitUi()
        {
            this.Text = "极客中枢 · 电脑同步输入 v" + CURRENT_VERSION_NAME;
            this.Size = new Size(392, 476);
            this.FormBorderStyle = FormBorderStyle.FixedSingle;
            this.MaximizeBox = false;
            this.StartPosition = FormStartPosition.CenterScreen;
            this.BackColor = Color.FromArgb(15, 23, 42);
            this.ForeColor = Color.FromArgb(241, 245, 249);
            this.Font = new Font("Microsoft YaHei UI", 9.5f);
            this.TopMost = true;

            lblStatus = new Label();
            lblStatus.Text = "○ 正在自动直连多台手机...";
            lblStatus.Location = new Point(14, 10);
            lblStatus.Size = new Size(350, 22);
            lblStatus.ForeColor = Color.FromArgb(251, 191, 36);
            lblStatus.Font = new Font("Microsoft YaHei UI", 10f, FontStyle.Bold);
            this.Controls.Add(lblStatus);

            lblLock = new Label();
            lblLock.Text = "输入锁定：等待开始输入自动锁定目标窗口";
            lblLock.Location = new Point(14, 34);
            lblLock.Size = new Size(350, 20);
            lblLock.ForeColor = Color.FromArgb(56, 189, 248);
            lblLock.Font = new Font("Microsoft YaHei UI", 8.8f);
            this.Controls.Add(lblLock);

            btnPause = new Button();
            btnPause.Text = "接收中（点此暂停）";
            btnPause.Location = new Point(14, 60);
            btnPause.Size = new Size(172, 30);
            btnPause.FlatStyle = FlatStyle.Flat;
            btnPause.BackColor = Color.FromArgb(5, 150, 105);
            btnPause.ForeColor = Color.White;
            btnPause.FlatAppearance.BorderSize = 0;
            btnPause.Click += delegate { TogglePause(); };
            this.Controls.Add(btnPause);

            btnUpdate = new Button();
            btnUpdate.Text = "检查新版本";
            btnUpdate.Location = new Point(196, 60);
            btnUpdate.Size = new Size(166, 30);
            btnUpdate.FlatStyle = FlatStyle.Flat;
            btnUpdate.BackColor = Color.FromArgb(51, 65, 85);
            btnUpdate.ForeColor = Color.White;
            btnUpdate.FlatAppearance.BorderSize = 0;
            btnUpdate.Click += delegate { CheckUpdateAsync(true); };
            this.Controls.Add(btnUpdate);

            chkLockInput = new CheckBox();
            chkLockInput.Text = "锁定输入窗口（仅点击新输入栏时切换）";
            chkLockInput.Location = new Point(14, 98);
            chkLockInput.Size = new Size(350, 24);
            chkLockInput.Checked = true;
            chkLockInput.ForeColor = Color.FromArgb(226, 232, 240);
            chkLockInput.CheckedChanged += delegate
            {
                lockInputEnabled = chkLockInput.Checked;
                if (!lockInputEnabled)
                {
                    ClearLockTarget();
                }
                else
                {
                    UpdateLockUiAndNotify();
                }
            };
            this.Controls.Add(chkLockInput);

            chkAutoStart = new CheckBox();
            chkAutoStart.Text = "开机默认后台自启动";
            chkAutoStart.Location = new Point(14, 124);
            chkAutoStart.Size = new Size(180, 24);
            chkAutoStart.ForeColor = Color.FromArgb(226, 232, 240);
            chkAutoStart.CheckedChanged += delegate { ApplyAutoStartRegistry(chkAutoStart.Checked); };
            this.Controls.Add(chkAutoStart);

            chkTopMost = new CheckBox();
            chkTopMost.Text = "窗口置顶";
            chkTopMost.Location = new Point(210, 124);
            chkTopMost.Size = new Size(120, 24);
            chkTopMost.Checked = true;
            chkTopMost.ForeColor = Color.FromArgb(226, 232, 240);
            chkTopMost.CheckedChanged += delegate { this.TopMost = chkTopMost.Checked; };
            this.Controls.Add(chkTopMost);

            btnVirtualMic = new Button();
            btnVirtualMic.Text = "检测虚拟声卡状态...";
            btnVirtualMic.Location = new Point(14, 152);
            btnVirtualMic.Size = new Size(348, 32);
            btnVirtualMic.FlatStyle = FlatStyle.Flat;
            btnVirtualMic.BackColor = Color.FromArgb(14, 116, 144);
            btnVirtualMic.ForeColor = Color.White;
            btnVirtualMic.FlatAppearance.BorderSize = 0;
            btnVirtualMic.Click += delegate { OnVirtualMicButtonClick(); };
            this.Controls.Add(btnVirtualMic);

            lblVoiceHotkey = new Label();
            lblVoiceHotkey.Text = "语音联动热键:";
            lblVoiceHotkey.Location = new Point(14, 194);
            lblVoiceHotkey.Size = new Size(92, 22);
            lblVoiceHotkey.ForeColor = Color.FromArgb(148, 163, 184);
            this.Controls.Add(lblVoiceHotkey);

            cmbVoiceHotkey = new ComboBox();
            cmbVoiceHotkey.DropDownStyle = ComboBoxStyle.DropDownList;
            cmbVoiceHotkey.Location = new Point(108, 190);
            cmbVoiceHotkey.Size = new Size(254, 24);
            cmbVoiceHotkey.BackColor = Color.FromArgb(30, 41, 59);
            cmbVoiceHotkey.ForeColor = Color.FromArgb(241, 245, 249);
            cmbVoiceHotkey.FlatStyle = FlatStyle.Flat;
            for (int i = 0; i < VOICE_HOTKEY_LABELS.Length; i++)
            {
                cmbVoiceHotkey.Items.Add(VOICE_HOTKEY_LABELS[i]);
            }
            voiceHotkeyMode = LoadVoiceHotkeyMode();
            int selIdx = Array.IndexOf(VOICE_HOTKEY_KEYS, voiceHotkeyMode);
            if (selIdx < 0) selIdx = 0;
            cmbVoiceHotkey.SelectedIndex = selIdx;
            cmbVoiceHotkey.SelectedIndexChanged += delegate
            {
                int idx = cmbVoiceHotkey.SelectedIndex;
                if (idx >= 0 && idx < VOICE_HOTKEY_KEYS.Length)
                {
                    voiceHotkeyMode = VOICE_HOTKEY_KEYS[idx];
                    SaveVoiceHotkeyMode(voiceHotkeyMode);
                    AppendPreview("[语音联动热键已切换 -> " + VOICE_HOTKEY_LABELS[idx] + "]\r\n");
                }
            };
            this.Controls.Add(cmbVoiceHotkey);

            keepMicHot = LoadKeepMicHot();
            chkKeepMicHot = new CheckBox();
            chkKeepMicHot.Text = "麦克风常驻热待机（按热键0秒瞬录，取消省电）";
            chkKeepMicHot.Location = new Point(14, 220);
            chkKeepMicHot.Size = new Size(350, 24);
            chkKeepMicHot.Checked = keepMicHot;
            chkKeepMicHot.ForeColor = Color.FromArgb(52, 211, 153);
            chkKeepMicHot.CheckedChanged += delegate
            {
                keepMicHot = chkKeepMicHot.Checked;
                SaveKeepMicHot(keepMicHot);
                if (keepMicHot)
                {
                    liveMicAppName = "热待机·随时可说";
                    AppendPreview("[已开启麦克风常驻热待机：按 Ctrl+Win / 语音键 0 延迟秒录]\r\n");
                }
                else
                {
                    AppendPreview("[已关闭常驻热待机：恢复按需极速唤醒(60ms检测)]\r\n");
                }
                UpdateLiveMicState();
            };
            this.Controls.Add(chkKeepMicHot);

            lblPreRoll = new Label();
            lblPreRoll.Text = "语音预录补发:";
            lblPreRoll.Location = new Point(14, 248);
            lblPreRoll.Size = new Size(92, 22);
            lblPreRoll.ForeColor = Color.FromArgb(148, 163, 184);
            this.Controls.Add(lblPreRoll);

            cmbPreRoll = new ComboBox();
            cmbPreRoll.DropDownStyle = ComboBoxStyle.DropDownList;
            cmbPreRoll.Location = new Point(108, 244);
            cmbPreRoll.Size = new Size(254, 24);
            cmbPreRoll.BackColor = Color.FromArgb(30, 41, 59);
            cmbPreRoll.ForeColor = Color.FromArgb(241, 245, 249);
            cmbPreRoll.FlatStyle = FlatStyle.Flat;
            for (int i = 0; i < PREROLL_LABELS.Length; i++)
            {
                cmbPreRoll.Items.Add(PREROLL_LABELS[i]);
            }
            preRollSeconds = LoadPreRollSec();
            if (preRollSeconds < 0 || preRollSeconds > 5) preRollSeconds = 1;
            cmbPreRoll.SelectedIndex = preRollSeconds;
            cmbPreRoll.SelectedIndexChanged += delegate
            {
                int idx = cmbPreRoll.SelectedIndex;
                if (idx >= 0 && idx <= 5)
                {
                    preRollSeconds = idx;
                    SavePreRollSec(idx);
                    AppendPreview("[语音预录补发已调整 -> " + PREROLL_LABELS[idx] + "]\r\n");
                }
            };
            this.Controls.Add(cmbPreRoll);

            bgInputNoSteal = LoadBgNoSteal();
            chkBgNoSteal = new CheckBox();
            chkBgNoSteal.Text = "后窗静默输入（看别的窗口时不抢前窗）";
            chkBgNoSteal.Location = new Point(14, 274);
            chkBgNoSteal.Size = new Size(350, 24);
            chkBgNoSteal.Checked = bgInputNoSteal;
            chkBgNoSteal.ForeColor = Color.FromArgb(96, 165, 250);
            chkBgNoSteal.CheckedChanged += delegate
            {
                bgInputNoSteal = chkBgNoSteal.Checked;
                SaveBgNoSteal(bgInputNoSteal);
                if (!bgInputNoSteal) UnpinViewWindow();
                AppendPreview(bgInputNoSteal ? "[已开启后窗静默输入：看别的窗口时锁定窗绝不抢前窗]\r\n" : "[已关闭后窗静默输入：输入时恢复切到前台]\r\n");
            };
            this.Controls.Add(chkBgNoSteal);

            btnAdminElevate = new Button();
            btnAdminElevate.Text = "测试当前语音输入开关（搜狗/讯飞/系统热键）";
            btnAdminElevate.Location = new Point(14, 302);
            btnAdminElevate.Size = new Size(348, 28);
            btnAdminElevate.FlatStyle = FlatStyle.Flat;
            btnAdminElevate.BackColor = Color.FromArgb(14, 116, 144);
            btnAdminElevate.ForeColor = Color.White;
            btnAdminElevate.FlatAppearance.BorderSize = 0;
            btnAdminElevate.Click += delegate
            {
                Thread t = new Thread(new ThreadStart(delegate
                {
                    try
                    {
                        string modeSnap = voiceHotkeyMode;
                        if (IsDoubaoMode(modeSnap))
                        {
                            bool vis = Win32Input.IsDoubaoVoiceVisible();
                            bool ok = Win32Input.TriggerDoubaoVoiceDirect(!vis);
                            AppendPreview(ok ? ("[直触豆包语音成功 -> " + (!vis ? "已开启" : "已停止") + "]\r\n") : "[未找到可见的豆包状态栏(OimeDirectUIWindow)]\r\n");
                        }
                        else
                        {
                            lock (win32InputLock)
                            {
                                EnsureLockedFocusBeforeTyping();
                                Thread.Sleep(30);
                                Win32Input.TriggerVoiceImeHotkey(modeSnap, !voiceCtrlWinActive);
                            }
                            int idx = Array.IndexOf(VOICE_HOTKEY_KEYS, modeSnap);
                            string lbl = (idx >= 0 && idx < VOICE_HOTKEY_LABELS.Length) ? VOICE_HOTKEY_LABELS[idx] : modeSnap;
                            AppendPreview("[已发送语音快捷键测试 -> " + lbl + "]\r\n");
                        }
                    }
                    catch { }
                }));
                t.IsBackground = true;
                t.Start();
            };
            this.Controls.Add(btnAdminElevate);

            txtPreview = new TextBox();
            txtPreview.Location = new Point(14, 336);
            txtPreview.Size = new Size(348, 92);
            txtPreview.Multiline = true;
            txtPreview.ReadOnly = true;
            txtPreview.ScrollBars = ScrollBars.Vertical;
            txtPreview.BackColor = Color.FromArgb(30, 41, 59);
            txtPreview.ForeColor = Color.FromArgb(203, 213, 225);
            txtPreview.BorderStyle = BorderStyle.FixedSingle;
            txtPreview.Text = "提示：已支持多台手机同时连接并并发操控（各自滑动/输入/控屏互不顶号）；手机开始输入即自动锁定目标窗口。";
            this.Controls.Add(txtPreview);
        }

        private void InitTray()
        {
            ContextMenuStrip menu = new ContextMenuStrip();
            menu.Items.Add("显示窗口", null, delegate { ShowFromTray(); });
            menu.Items.Add("暂停 / 恢复同步", null, delegate { TogglePause(); });
            menu.Items.Add("清除当前窗口锁定", null, delegate { ClearLockTarget(); });
            ToolStripMenuItem hoverItem = new ToolStripMenuItem("光标移到哪自动切哪个窗口");
            hoverItem.Checked = autoFocusUnderCursor;
            hoverItem.Click += delegate
            {
                autoFocusUnderCursor = !autoFocusUnderCursor;
                hoverItem.Checked = autoFocusUnderCursor;
                try { trayIcon.ShowBalloonTip(1500, "光标跟手切窗口/标签页", autoFocusUnderCursor ? "已开启：光标移到任意窗口或浏览器标签页自动切换" : "已关闭：需手动点击切换窗口", ToolTipIcon.Info); } catch { }
            };
            menu.Items.Add(hoverItem);
            menu.Items.Add("检查更新", null, delegate { CheckUpdateAsync(true); });
            menu.Items.Add("退出程序", null, delegate { ExitApp(); });

            trayIcon = new NotifyIcon();
            trayIcon.Icon = SystemIcons.Application;
            trayIcon.Text = "极客中枢 · 电脑同步输入";
            trayIcon.ContextMenuStrip = menu;
            trayIcon.Visible = true;
            trayIcon.DoubleClick += delegate { ShowFromTray(); };
        }

        private void ShowFromTray()
        {
            this.Show();
            this.WindowState = FormWindowState.Normal;
            this.Activate();
        }

        protected override void OnFormClosing(FormClosingEventArgs e)
        {
            if (!forceExit && e.CloseReason == CloseReason.UserClosing)
            {
                e.Cancel = true;
                this.Hide();
                trayIcon.ShowBalloonTip(1500, "极客中枢已最小化到托盘", "后台持续保持连接，双击托盘图标可重新打开。", ToolTipIcon.Info);
                return;
            }
            UnpinViewWindow();
            appRunning = false;
            CloseActiveTcp();
            if (trayIcon != null)
            {
                trayIcon.Visible = false;
                trayIcon.Dispose();
            }
            base.OnFormClosing(e);
        }

        private void ExitApp()
        {
            rctrlHeldByPhone = false;
            forceExit = true;
            this.Close();
        }

        private void TogglePause()
        {
            syncPaused = !syncPaused;
            if (syncPaused)
            {
                btnPause.Text = "已暂停（点此恢复）";
                btnPause.BackColor = Color.FromArgb(220, 38, 38);
            }
            else
            {
                btnPause.Text = "接收中（点此暂停）";
                btnPause.BackColor = Color.FromArgb(5, 150, 105);
            }
        }

        private void SetLockTarget(IntPtr hWnd)
        {
            if (hWnd == IntPtr.Zero || hWnd == selfHwnd || !Win32Input.IsWindow(hWnd) || Win32Input.IsIgnoredLockWindow(hWnd)) return;
            string title = Win32Input.GetWindowTitleShort(hWnd);
            if (string.IsNullOrEmpty(title)) title = "目标窗口";
            bool changed = false;
            lock (lockTargetSync)
            {
                if (lockedHwnd != hWnd || lockedTitle != title)
                {
                    lockedHwnd = hWnd;
                    lockedTitle = title;
                    changed = true;
                }
            }
            if (changed)
            {
                UpdateLockUiAndNotify();
            }
        }

        private void ClearLockTarget()
        {
            UnpinViewWindow();
            lock (lockTargetSync)
            {
                lockedHwnd = IntPtr.Zero;
                lockedTitle = "";
            }
            UpdateLockUiAndNotify();
        }

        private void UpdateLockUiAndNotify()
        {
            bool enabled = lockInputEnabled;
            string title;
            IntPtr hwnd;
            lock (lockTargetSync)
            {
                hwnd = lockedHwnd;
                title = lockedTitle;
            }
            string uiText;
            if (!enabled)
            {
                uiText = "输入锁定：已关闭（跟随当前窗口）";
            }
            else if (hwnd != IntPtr.Zero && Win32Input.IsWindow(hwnd))
            {
                uiText = "已锁定输入窗口：" + title;
            }
            else
            {
                uiText = "输入锁定：等待开始输入自动锁定目标窗口";
            }
            SafeUi(delegate { lblLock.Text = uiText; });
            SendLockStateToPhone(enabled, (hwnd != IntPtr.Zero && Win32Input.IsWindow(hwnd)) ? title : "");
        }

        private List<PhoneSession> GetActiveSessionsSnapshot()
        {
            lock (sessionsLock)
            {
                return new List<PhoneSession>(phoneSessions.Values);
            }
        }

        private void BroadcastLineToAllPhones(string line)
        {
            List<PhoneSession> list = GetActiveSessionsSnapshot();
            for (int i = 0; i < list.Count; i++)
            {
                list[i].TrySendLine(line);
            }
        }

        private void UpdateConnectedStatusUi()
        {
            List<string> ips = new List<string>();
            lock (sessionsLock)
            {
                foreach (KeyValuePair<string, PhoneSession> kv in phoneSessions)
                {
                    if (kv.Value.Alive) ips.Add(kv.Key);
                }
            }
            if (ips.Count == 0)
            {
                UpdateStatus("○ 正在自动直连多台手机...", Color.FromArgb(251, 191, 36));
            }
            else if (ips.Count == 1)
            {
                UpdateStatus("● 已直连 1 台手机 (" + ips[0] + ")", Color.FromArgb(52, 211, 153));
            }
            else
            {
                string joined = string.Join(", ", ips.ToArray());
                if (joined.Length > 34) joined = ips[0] + " 等";
                UpdateStatus("● 已同时连接 " + ips.Count + " 台手机 (" + joined + ")", Color.FromArgb(52, 211, 153));
            }
        }

        private void SendSelectionStateToPhone(bool hasSel)
        {
            string line = hasSel ? "{\"type\":\"sel_state\",\"has_sel\":true}" : "{\"type\":\"sel_state\",\"has_sel\":false}";
            BroadcastLineToAllPhones(line);
        }

        private void SelectionMonitorWorker()
        {
            int lastSent = -1;
            while (appRunning)
            {
                try
                {
                    List<PhoneSession> sessions = GetActiveSessionsSnapshot();
                    if (sessions.Count == 0)
                    {
                        lastSent = -1;
                        lastKnownSelState = -1;
                        Thread.Sleep(250);
                        continue;
                    }
                    bool anyPadTouch = false;
                    for (int i = 0; i < sessions.Count; i++)
                    {
                        if (sessions[i].Alive && sessions[i].PadTouchActive)
                        {
                            anyPadTouch = true;
                            break;
                        }
                    }
                    if (anyPadTouch && !syncPaused)
                    {
                        lock (win32InputLock)
                        {
                            ActivateWindowUnderCursorClean();
                        }
                    }
                    bool hasSel = Win32Input.HasActiveSelection();
                    int stateInt = hasSel ? 1 : 0;
                    lastKnownSelState = stateInt;
                    if (stateInt != lastSent)
                    {
                        lastSent = stateInt;
                        SendSelectionStateToPhone(hasSel);
                    }
                }
                catch { }
                Thread.Sleep(100);
            }
        }

        private void PcStatsAndClipMonitorWorker()
        {
            uint lastClipSeq = 0;
            JavaScriptSerializer json = new JavaScriptSerializer(); json.MaxJsonLength = 8 * 1024 * 1024;
            while (appRunning)
            {
                try
                {
                    List<PhoneSession> sessions = GetActiveSessionsSnapshot();
                    if (sessions.Count > 0)
                    {
                        int cpu = Win32Input.GetCpuPercent();
                        int ram = Win32Input.GetRamPercent();
                        BroadcastLineToAllPhones("{\"type\":\"pc_stats\",\"cpu\":" + cpu + ",\"ram\":" + ram + "}");

                        uint curSeq = Win32Input.GetClipboardSequenceNumber();
                        if (curSeq != lastClipSeq)
                        {
                            lastClipSeq = curSeq;
                            string clipCopy = null;
                            SafeUi(delegate
                            {
                                try
                                {
                                    if (Clipboard.ContainsText())
                                    {
                                        clipCopy = Clipboard.GetText();
                                    }
                                }
                                catch { }
                            });
                            if (!string.IsNullOrEmpty(clipCopy))
                            {
                                if (clipCopy.Length > 300) clipCopy = clipCopy.Substring(0, 300);
                                Dictionary<string, object> p = new Dictionary<string, object>();
                                p["type"] = "clip_push";
                                p["text"] = clipCopy;
                                BroadcastLineToAllPhones(json.Serialize(p));
                            }
                        }
                    }
                }
                catch { }
                Thread.Sleep(1500);
            }
        }

        private void SendLockStateToPhone(bool enabled, string title)
        {
            try
            {
                JavaScriptSerializer json = new JavaScriptSerializer();
                Dictionary<string, object> payload = new Dictionary<string, object>();
                payload["type"] = "lock_state";
                payload["enabled"] = enabled;
                payload["title"] = title ?? "";
                string line = json.Serialize(payload);
                BroadcastLineToAllPhones(line);
            }
            catch { }
        }

        private static string GetPrimaryLanIp()
        {
            try
            {
                HashSet<string> ips = GetLocalLanIps();
                string fallback = "";
                foreach (string ip in ips)
                {
                    if (ip.StartsWith("192.168.")) return ip;
                    if (string.IsNullOrEmpty(fallback)) fallback = ip;
                }
                return fallback;
            }
            catch { return ""; }
        }

        private void SendInitialStateToSession(PhoneSession session)
        {
            try
            {
                string pcIp = GetPrimaryLanIp();
                if (!string.IsNullOrEmpty(pcIp))
                {
                    session.TrySendLine("{\"type\":\"pc_hello\",\"ip\":\"" + pcIp + "\",\"rport\":8098}");
                }
                bool enabled = lockInputEnabled;
                string title;
                IntPtr hwnd;
                lock (lockTargetSync)
                {
                    hwnd = lockedHwnd;
                    title = lockedTitle;
                }
                JavaScriptSerializer json = new JavaScriptSerializer();
                Dictionary<string, object> payload = new Dictionary<string, object>();
                payload["type"] = "lock_state";
                payload["enabled"] = enabled;
                payload["title"] = (hwnd != IntPtr.Zero && Win32Input.IsWindow(hwnd)) ? (title ?? "") : "";
                session.TrySendLine(json.Serialize(payload));

                int sel = lastKnownSelState;
                if (sel >= 0)
                {
                    session.TrySendLine(sel == 1 ? "{\"type\":\"sel_state\",\"has_sel\":true}" : "{\"type\":\"sel_state\",\"has_sel\":false}");
                }
            }
            catch { }
        }

        private void EnsureLockedFocusBeforeTyping()
        {
            if (!lockInputEnabled) return;
            IntPtr target;
            lock (lockTargetSync)
            {
                target = lockedHwnd;
            }
            if (target == IntPtr.Zero || !Win32Input.IsWindow(target))
            {
                IntPtr fg = Win32Input.GetForegroundWindow();
                if (fg != IntPtr.Zero && fg != selfHwnd)
                {
                    SetLockTarget(fg);
                    target = fg;
                }
            }
            if (target != IntPtr.Zero && Win32Input.IsWindow(target))
            {
                IntPtr fgNow = Win32Input.GetForegroundWindow();
                if (bgInputNoSteal && fgNow != IntPtr.Zero && fgNow != selfHwnd && fgNow != target)
                {
                    // Keep the window user is currently reading visually on top while lockedHwnd receives input behind it!
                    PinViewWindowAboveLocked(fgNow);
                }
                Win32Input.FocusWindow(target);
            }
        }

        private void LoadConfigAndAutoStart()
        {
            bool firstRun = !File.Exists(configPath);
            if (!firstRun)
            {
                try
                {
                    string[] lines = File.ReadAllLines(configPath, Encoding.UTF8);
                    lock (sessionsLock)
                    {
                        for (int i = 0; i < lines.Length; i++)
                        {
                            string savedIp = lines[i].Trim();
                            if (!string.IsNullOrEmpty(savedIp) && savedIp != "127.0.0.1" && !knownIps.Contains(savedIp))
                            {
                                knownIps.Add(savedIp);
                            }
                        }
                    }
                }
                catch { }
            }

            bool regEnabled = IsAutoStartRegistered();
            if (firstRun && !regEnabled)
            {
                ApplyAutoStartRegistry(true);
                regEnabled = true;
                try { File.WriteAllText(configPath, "", Encoding.UTF8); } catch { }
            }
            chkAutoStart.Checked = regEnabled;
        }

        private bool IsAutoStartRegistered()
        {
            try
            {
                using (RegistryKey key = Registry.CurrentUser.OpenSubKey(RUN_REG_PATH, false))
                {
                    if (key == null) return false;
                    object val = key.GetValue(RUN_REG_NAME);
                    return val != null && val.ToString().Length > 0;
                }
            }
            catch { return false; }
        }

        private void ApplyAutoStartRegistry(bool enable)
        {
            try
            {
                using (RegistryKey key = Registry.CurrentUser.OpenSubKey(RUN_REG_PATH, true))
                {
                    if (key == null) return;
                    if (enable)
                    {
                        string cmd = "\"" + Application.ExecutablePath + "\" --tray";
                        key.SetValue(RUN_REG_NAME, cmd);
                    }
                    else
                    {
                        key.DeleteValue(RUN_REG_NAME, false);
                    }
                }
            }
            catch { }
        }

        private string LoadVoiceHotkeyMode()
        {
            try
            {
                using (RegistryKey key = Registry.CurrentUser.OpenSubKey(APP_REG_PATH, false))
                {
                    if (key != null)
                    {
                        object val = key.GetValue("VoiceHotkeyModeV2");
                        if (val != null)
                        {
                            string s = Convert.ToString(val);
                            if (Array.IndexOf(VOICE_HOTKEY_KEYS, s) >= 0) return s;
                        }
                    }
                }
            }
            catch { }
            return "sogou_ctrl_shift_v";
        }

        private void SaveVoiceHotkeyMode(string mode)
        {
            try
            {
                using (RegistryKey key = Registry.CurrentUser.CreateSubKey(APP_REG_PATH))
                {
                    if (key != null) key.SetValue("VoiceHotkeyModeV2", mode ?? "sogou_ctrl_shift_v", RegistryValueKind.String);
                }
            }
            catch { }
        }

        private static bool IsRunningAsAdmin()
        {
            try
            {
                WindowsIdentity id = WindowsIdentity.GetCurrent();
                WindowsPrincipal p = new WindowsPrincipal(id);
                return p.IsInRole(WindowsBuiltInRole.Administrator);
            }
            catch { return false; }
        }

        private void RestartAsAdmin()
        {
            try
            {
                UnpinViewWindow();
                ProcessStartInfo psi = new ProcessStartInfo();
                psi.FileName = Application.ExecutablePath;
                psi.UseShellExecute = true;
                psi.Verb = "runas";
                Process.Start(psi);
                forceExit = true;
                appRunning = false;
                CloseActiveTcp();
                Application.Exit();
            }
            catch (Exception ex)
            {
                AppendPreview("[管理员提权取消或失败: " + ex.Message + "]\r\n");
            }
        }

        private int LoadPreRollSec()
        {
            try
            {
                using (RegistryKey key = Registry.CurrentUser.OpenSubKey(APP_REG_PATH, false))
                {
                    if (key != null)
                    {
                        object v = key.GetValue("PreRollSec");
                        if (v != null)
                        {
                            int n;
                            if (int.TryParse(v.ToString(), out n) && n >= 0 && n <= 5) return n;
                        }
                    }
                }
            }
            catch { }
            return 1;
        }

        private void SavePreRollSec(int sec)
        {
            try
            {
                using (RegistryKey key = Registry.CurrentUser.CreateSubKey(APP_REG_PATH))
                {
                    if (key != null) key.SetValue("PreRollSec", sec, RegistryValueKind.DWord);
                }
            }
            catch { }
        }

        private bool LoadBgNoSteal()
        {
            try
            {
                using (RegistryKey key = Registry.CurrentUser.OpenSubKey(APP_REG_PATH, false))
                {
                    if (key != null)
                    {
                        object v = key.GetValue("BgInputNoStealV3");
                        if (v != null) return Convert.ToInt32(v) != 0;
                    }
                }
            }
            catch { }
            return true;
        }

        private void SaveBgNoSteal(bool enabled)
        {
            try
            {
                using (RegistryKey key = Registry.CurrentUser.CreateSubKey(APP_REG_PATH))
                {
                    if (key != null) key.SetValue("BgInputNoStealV3", enabled ? 1 : 0, RegistryValueKind.DWord);
                }
            }
            catch { }
        }

        private void UnpinViewWindow()
        {
            UnpinViewWindowAndCheck();
        }

        private bool UnpinViewWindowAndCheck()
        {
            IntPtr oldPin;
            lock (lockTargetSync)
            {
                oldPin = pinnedViewHwnd;
                pinnedViewHwnd = IntPtr.Zero;
            }
            if (oldPin != IntPtr.Zero && Win32Input.IsWindow(oldPin))
            {
                Win32Input.SetWindowTopMost(oldPin, false);
                return true;
            }
            return false;
        }

        private void ActivateWindowUnderCursorClean()
        {
            bool hadPin = UnpinViewWindowAndCheck();
            lastUserBrowseTick = Environment.TickCount;
            Win32Input.ActivateWindowUnderCursor(selfHwnd, hadPin);
        }

        private void PinViewWindowAboveLocked(IntPtr viewHwnd)
        {
            if (viewHwnd == IntPtr.Zero || viewHwnd == selfHwnd || !Win32Input.IsWindow(viewHwnd)) return;
            IntPtr oldPin = IntPtr.Zero;
            lock (lockTargetSync)
            {
                if (viewHwnd == lockedHwnd) return;
                if (pinnedViewHwnd != viewHwnd)
                {
                    oldPin = pinnedViewHwnd;
                    pinnedViewHwnd = viewHwnd;
                }
            }
            if (oldPin != IntPtr.Zero && oldPin != viewHwnd && Win32Input.IsWindow(oldPin))
            {
                Win32Input.SetWindowTopMost(oldPin, false);
            }
            Win32Input.SetWindowTopMost(viewHwnd, true);
        }

        private bool LoadKeepMicHot()
        {
            try
            {
                using (RegistryKey key = Registry.CurrentUser.OpenSubKey(APP_REG_PATH, false))
                {
                    if (key != null)
                    {
                        object val = key.GetValue("KeepMicHot");
                        if (val != null) return Convert.ToInt32(val) != 0;
                    }
                }
            }
            catch { }
            return true;
        }

        private void SaveKeepMicHot(bool enable)
        {
            try
            {
                using (RegistryKey key = Registry.CurrentUser.CreateSubKey(APP_REG_PATH))
                {
                    if (key != null) key.SetValue("KeepMicHot", enable ? 1 : 0, RegistryValueKind.DWord);
                }
            }
            catch { }
        }

        private void SaveIpConfig(string ip)
        {
            if (string.IsNullOrEmpty(ip) || ip == "127.0.0.1") return;
            try
            {
                List<string> snapshot;
                lock (sessionsLock)
                {
                    if (!knownIps.Contains(ip))
                    {
                        knownIps.Add(ip);
                        while (knownIps.Count > 24) knownIps.RemoveAt(0);
                    }
                    snapshot = new List<string>(knownIps);
                }
                File.WriteAllLines(configPath, snapshot.ToArray(), Encoding.UTF8);
            }
            catch { }
        }

        private void CloseActiveTcp()
        {
            rctrlHeldByPhone = false;
            CloseActiveMicTcp();
            List<PhoneSession> list;
            lock (sessionsLock)
            {
                list = new List<PhoneSession>(phoneSessions.Values);
                phoneSessions.Clear();
                connectingIps.Clear();
            }
            for (int i = 0; i < list.Count; i++)
            {
                list[i].CloseAll();
            }
        }

        private bool workersStarted = false;
        private void HoverTabWatcherWorker()
        {
            int anchorX = -99999;
            int anchorY = -99999;
            int settleStartTick = 0;
            bool checkedAtAnchor = false;
            string lastTabKey = "";
            int lastTabSwitchTick = 0;

            while (!forceExit)
            {
                try
                {
                    Thread.Sleep(45);
                    if (syncPaused || !autoFocusUnderCursor)
                    {
                        checkedAtAnchor = false;
                        continue;
                    }
                    int nowTick = Environment.TickCount;
                    // Only run within 2.5s of phone touchpad movement so physical PC mouse is unaffected
                    if (unchecked(nowTick - lastTouchMoveTick) > 2500)
                    {
                        checkedAtAnchor = false;
                        continue;
                    }
                    int cx, cy;
                    if (!Win32Input.GetCursorPosition(out cx, out cy)) continue;
                    int dx = cx - anchorX;
                    int dy = cy - anchorY;
                    if (dx * dx + dy * dy > 256) // moved > 16px
                    {
                        anchorX = cx;
                        anchorY = cy;
                        settleStartTick = nowTick;
                        checkedAtAnchor = false;
                    }
                    else if (!checkedAtAnchor && unchecked(nowTick - settleStartTick) >= 130)
                    {
                        checkedAtAnchor = true;
                        bool hadPin = UnpinViewWindowAndCheck();
                        if (hadPin) Win32Input.ActivateWindowUnderCursor(selfHwnd, true);
                        Win32Input.TrySwitchHoverTab(selfHwnd, ref lastTabKey, ref lastTabSwitchTick);
                    }
                }
                catch { }
            }
        }

        private void StartBackgroundWorkers()
        {
            if (workersStarted) return;
            workersStarted = true;

            Thread vpnWatchThread = new Thread(VpnRouteWatchdogWorker);
            vpnWatchThread.IsBackground = true;
            vpnWatchThread.Start();

            Thread udpThread = new Thread(UdpDiscoveryWorker);
            udpThread.IsBackground = true;
            udpThread.Start();

            Thread tcpThread = new Thread(TcpClientWorker);
            tcpThread.IsBackground = true;
            tcpThread.Start();

            Thread clickMonitor = new Thread(InputBarClickMonitorWorker);
            clickMonitor.IsBackground = true;
            clickMonitor.Start();

            Thread lanScanThread = new Thread(LanSubnetScannerWorker);
            lanScanThread.IsBackground = true;
            lanScanThread.Start();

            Thread revTcpThread = new Thread(ReverseTcpServerWorker);
            revTcpThread.IsBackground = true;
            revTcpThread.Start();

            Thread otaHttpThread = new Thread(OtaHttpPullServerWorker);
            otaHttpThread.IsBackground = true;
            otaHttpThread.Start();

            Thread aiRelayThread = new Thread(RetroAiRelayServerWorker);
            aiRelayThread.IsBackground = true;
            aiRelayThread.Start();

            Thread revMicThread = new Thread(ReverseMicServerWorker);
            revMicThread.IsBackground = true;
            revMicThread.Start();

            Thread streamThread = new Thread(ScreenStreamWorker);
            streamThread.IsBackground = true;
            streamThread.Start();

            Thread selThread = new Thread(SelectionMonitorWorker);
            selThread.IsBackground = true;
            selThread.Start();

            Thread hoverTabThread = new Thread(HoverTabWatcherWorker);
            hoverTabThread.IsBackground = true;
            hoverTabThread.Start();

            Thread statsThread = new Thread(PcStatsAndClipMonitorWorker);
            statsThread.IsBackground = true;
            statsThread.Start();

            Thread micMonThread = new Thread(PcMicUsageMonitorWorker);
            micMonThread.IsBackground = true;
            micMonThread.Start();

            Thread updateThread = new Thread(new ThreadStart(delegate
            {
                Thread.Sleep(5000);
                CheckUpdateAsync(false);
            }));
            updateThread.IsBackground = true;
            updateThread.Start();
        }

        // 监听鼠标左键点击：只有点进“输入栏”（I型光标或存在输入 Caret）时才自动切换锁定窗口；点别的界面看内容绝不切换
        private void ScheduleDoubaoHandoff(IntPtr targetWin)
        {
            if (targetWin == IntPtr.Zero || !Win32Input.IsWindow(targetWin)) return;
            bool needSpawn = false;
            lock (handoffQueueLock)
            {
                pendingHandoffHwnd = targetWin;
                handoffGeneration++;
                if (!rebindingDoubaoVoice)
                {
                    rebindingDoubaoVoice = true;
                    needSpawn = true;
                }
            }
            if (!needSpawn) return;

            Thread rt = new Thread(new ThreadStart(delegate
            {
                try
                {
                    while (appRunning)
                    {
                        IntPtr curTarget;
                        int myGen;
                        lock (handoffQueueLock)
                        {
                            curTarget = pendingHandoffHwnd;
                            myGen = handoffGeneration;
                            pendingHandoffHwnd = IntPtr.Zero;
                            if (curTarget == IntPtr.Zero)
                            {
                                rebindingDoubaoVoice = false;
                                return;
                            }
                        }

                        if (!voiceSessionWanted || !Win32Input.IsWindow(curTarget))
                        {
                            continue;
                        }

                        int t0 = Environment.TickCount;
                        IntPtr prevWin = lastVoiceBoundHwnd;
                        lastHandoffStartTick = t0 & 0x7FFFFFFF;
                        lastVoiceBoundHwnd = curTarget;

                        // Flush any stale Window 1 audio queue immediately so Window 2 starts with 0ms audio backlog!
                        VirtualMicPlayer pClr = activeMicPlayer;
                        if (pClr != null) pClr.ResetWaveQueue();
                        lastFlushedPreRollMs = 0;

                        // Phase 1 (CRITICAL): Commit underlined TSF composition text in prevWin BEFORE switching!
                        // Stopping Doubao while prevWin holds focus commits the underlined sentence permanently
                        // into prevWin instead of discarding/undoing it!
                        if (Win32Input.IsDoubaoVoiceVisible())
                        {
                            lock (win32InputLock)
                            {
                                if (prevWin != IntPtr.Zero && prevWin != curTarget && Win32Input.IsWindow(prevWin))
                                {
                                    Win32Input.FocusWindow(prevWin);
                                    Thread.Sleep(18);
                                }
                                Win32Input.TriggerDoubaoVoiceDirect(false, true);
                            }
                            // Allow prevWin's TSF edit box 40ms to finalize and lock in the committed text
                            Thread.Sleep(40);
                        }

                        // If user already clicked another window while committing, skip straight to newest window!
                        if (handoffGeneration != myGen || !voiceSessionWanted) continue;

                        // Phase 2: Focus newest target window + verified fast open
                        bool reopened = false;
                        for (int tryIdx = 0; tryIdx < 3 && !reopened; tryIdx++)
                        {
                            if (handoffGeneration != myGen || !voiceSessionWanted || !Win32Input.IsWindow(curTarget)) break;
                            lock (win32InputLock)
                            {
                                Win32Input.FocusWindow(curTarget);
                                Thread.Sleep(18);
                                reopened = Win32Input.TriggerDoubaoVoiceDirect(true, true);
                            }
                            if (!reopened && handoffGeneration == myGen && voiceSessionWanted)
                            {
                                Thread.Sleep(25);
                            }
                        }

                        if (handoffGeneration != myGen) continue;

                        if (reopened)
                        {
                            voiceCtrlWinActive = true;
                            lastDoubaoActiveTick = Environment.TickCount & 0x7FFFFFFF;
                            // Keep audio queue fresh right as Doubao opens on the new window (0ms lag!)
                            VirtualMicPlayer pPost = activeMicPlayer;
                            if (pPost != null) pPost.ResetWaveQueue();
                        }
                        int elapsedMs = Math.Max(0, Environment.TickCount - t0);
                        string winName = Win32Input.GetWindowTitleShort(curTarget);
                        AppendPreview(reopened
                                ? ("[0延迟接力成功 (" + elapsedMs + "ms) -> 已切到: " + winName + "]\r\n")
                                : ("[语音接力重试未响应 (" + elapsedMs + "ms): " + winName + "]\r\n"));
                    }
                }
                catch { }
                finally
                {
                    lock (handoffQueueLock)
                    {
                        rebindingDoubaoVoice = false;
                    }
                }
            }));
            rt.IsBackground = true;
            rt.Start();
        }

        private void InputBarClickMonitorWorker()
        {
            bool wasDown = false;
            bool wasDoubaoVis = false;
            long lastAutoPreRollMs = 0;
            while (appRunning)
            {
                try
                {
                    int nowTick32 = Environment.TickCount & 0x7FFFFFFF;
                    bool doubaoVisNow = Win32Input.IsDoubaoVoiceVisible();
                    if (doubaoVisNow)
                    {
                        lastDoubaoActiveTick = nowTick32;
                    }

                    // 1. Edge detection on Doubao's OimeVoiceWaveWindow
                    if (doubaoVisNow && !wasDoubaoVis)
                    {
                        voiceCtrlWinActive = true;
                        voiceSessionWanted = true;
                        IntPtr fgStart = Win32Input.GetForegroundWindow();
                        if (fgStart != IntPtr.Zero && fgStart != selfHwnd && !Win32Input.IsIgnoredLockWindow(fgStart))
                        {
                            lastVoiceBoundHwnd = fgStart;
                        }
                        // CRITICAL: On window-switch handoff, DO NOT sleep 380ms & replay Window 1's old pre-roll audio!
                        // Replaying 1~3s of old pre-roll audio was what caused the 2~3s delay before Window 2's first word!
                        bool isFromHandoff = (lastHandoffStartTick > 0) && (Math.Abs(nowTick32 - lastHandoffStartTick) < 1800);
                        if (!isFromHandoff && Math.Abs(nowTick32 - lastAutoPreRollMs) > 800)
                        {
                            lastAutoPreRollMs = nowTick32;
                            int secSnap = preRollSeconds;
                            if (secSnap > 0)
                            {
                                Thread pt = new Thread(new ThreadStart(delegate
                                {
                                    try
                                    {
                                        Thread.Sleep(260);
                                        if (!Win32Input.IsDoubaoVoiceVisible()) return;
                                        VirtualMicPlayer p = activeMicPlayer;
                                        int preMs = (p != null) ? p.FlushPreRoll(secSnap) : 0;
                                        lastFlushedPreRollMs = preMs;
                                        if (p == null) AppendPreview("[提示：当前无预录音频，请确认已勾选“麦克风常驻热待机”且手机已连接]\r\n");
                                        else if (preMs > 0) AppendPreview("[豆包录音已就绪 · 已智能去静音并补录前 " + preMs + "ms 语音]\r\n");
                                        else AppendPreview("[豆包录音已就绪 · 前段无声，已保持 0 延迟实时收音]\r\n");
                                    }
                                    catch { }
                                }));
                                pt.IsBackground = true;
                                pt.Start();
                            }
                        }
                    }
                    else if (!doubaoVisNow && wasDoubaoVis)
                    {
                        VirtualMicPlayer p = activeMicPlayer;
                        lastFlushedPreRollMs = 0;
                        if (p != null) p.ResetWaveQueue();

                        // Only treat Doubao closing as intentional user stop if:
                        // NOT rebinding, NOT clicking another window in the last 1000ms, AND still on the exact same window!
                        IntPtr fgNow = Win32Input.GetForegroundWindow();
                        bool recentClick = (lastMouseClickTick > 0) && (Math.Abs(nowTick32 - lastMouseClickTick) <= 1000);
                        if (!rebindingDoubaoVoice && !recentClick && fgNow == lastVoiceBoundHwnd)
                        {
                            voiceSessionWanted = false;
                            voiceCtrlWinActive = false;
                        }
                    }
                    wasDoubaoVis = doubaoVisNow;

                    // 2. Monitor mouse click immediately on WM_LBUTTONDOWN (no slow 120ms wait for mouse-up!)
                    bool down = Win32Input.IsLeftMouseDown();
                    if (down && !wasDown)
                    {
                        lastMouseClickTick = nowTick32;
                        bool ibeamAtClick = Win32Input.IsIBeamCursor();
                        // Windows switches foreground window immediately on mouse-down (~15-20ms)
                        Thread.Sleep(22);
                        IntPtr fg = Win32Input.GetForegroundWindow();

                        // If user intentionally clicked Doubao's own status bar / wave window while active -> stop session!
                        if (Win32Input.IsDoubaoUiWindow(fg))
                        {
                            if (doubaoVisNow || wasDoubaoVis)
                            {
                                voiceSessionWanted = false;
                                voiceCtrlWinActive = false;
                                lastDoubaoActiveTick = 0;
                            }
                        }
                        else if (fg != IntPtr.Zero && fg != selfHwnd && !Win32Input.IsIgnoredLockWindow(fg))
                        {
                            bool hasCaret = Win32Input.WindowHasCaret(fg);
                            bool isEditable = hasCaret || Win32Input.IsFocusedEditableControl();
                            if (ibeamAtClick || isEditable)
                            {
                                UnpinViewWindow();
                                if (lockInputEnabled)
                                {
                                    SetLockTarget(fg);
                                }
                                // Authoritative multi-window handoff:
                                // As long as voiceSessionWanted is true, clicking ANY editable window (even after
                                // clicking multiple tabs/windows rapidly!) ALWAYS keeps Doubao alive on the newest window!
                                bool needHandoff = IsDoubaoMode(voiceHotkeyMode) && voiceSessionWanted && (!Win32Input.IsDoubaoVoiceVisible() || fg != lastVoiceBoundHwnd);
                                if (needHandoff)
                                {
                                    ScheduleDoubaoHandoff(fg);
                                }
                            }
                            else
                            {
                                // 点击任意非编辑窗口时：立刻解除旧置顶（绝不把窗口锁死在 HWND_TOPMOST 挡住其他窗口），
                                // 同时保留 lockedHwnd 不跑偏；仅在实际打字时由 EnsureLockedFocusBeforeTyping 临时保护前窗。
                                UnpinViewWindow();
                                lastUserBrowseTick = nowTick32;
                            }
                        }
                    }
                    wasDown = down;

                    // 3. 静默后台快锁守护：仅在手机按住语音键期间且用户未在浏览/滚动/点击其他窗口时才执行，
                    // 绝不在打字结束后 12 秒内抢夺前台或偷偷给窗口挂 HWND_TOPMOST 导致切窗失败！
                    bool browsingOther = (lastUserBrowseTick != 0 && unchecked(nowTick32 - lastUserBrowseTick) < 2500);
                    if (lockInputEnabled && rctrlHeldByPhone && !browsingOther && unchecked(nowTick32 - lastSilentLockGuardTick) >= 350)
                    {
                        lastSilentLockGuardTick = nowTick32;
                        IntPtr targetLock;
                        lock (lockTargetSync) { targetLock = lockedHwnd; }
                        if (targetLock != IntPtr.Zero && Win32Input.IsWindow(targetLock))
                        {
                            IntPtr fgNow = Win32Input.GetForegroundWindow();
                            if (fgNow != IntPtr.Zero && fgNow != selfHwnd && fgNow != targetLock && !Win32Input.IsIgnoredLockWindow(fgNow))
                            {
                                lock (win32InputLock)
                                {
                                    if (bgInputNoSteal)
                                    {
                                        PinViewWindowAboveLocked(fgNow);
                                    }
                                    Win32Input.FocusWindow(targetLock);
                                }
                            }
                        }
                    }
                }
                catch { }
                Thread.Sleep(12);
            }
        }

        private static bool IsVpnOrVirtualAdapter(NetworkInterface nic)
        {
            if (nic == null) return true;
            if (nic.NetworkInterfaceType == NetworkInterfaceType.Loopback ||
                nic.NetworkInterfaceType == NetworkInterfaceType.Tunnel) return true;
            string text = ((nic.Name ?? "") + " " + (nic.Description ?? "")).ToLowerInvariant();
            string[] bad = new string[] {
                "clash", "mihomo", "meta", "sing-box", "singbox", "wintun", "tun", "tap-", "tap ",
                "openvpn", "wireguard", "v2ray", "nekoray", "flclash", "hiddify", "shadowsocks",
                "surge", "letsvpn", "quickq", "astrill", "nord", "expressvpn", "proton", "mullvad",
                "vpn", "vmware", "virtualbox", "hyper-v", "wsl", "tailscale", "zerotier", "radmin",
                "hamachi", "loopback", "pseudo"
            };
            for (int i = 0; i < bad.Length; i++)
            {
                if (text.Contains(bad[i])) return true;
            }
            return false;
        }

        private static bool IsFakeIpRange(byte[] b)
        {
            return b != null && b.Length == 4 && b[0] == 198 && (b[1] == 18 || b[1] == 19);
        }

        private static bool IsSameSubnetV4(byte[] ipA, byte[] ipB, byte[] mask)
        {
            if (ipA == null || ipB == null || mask == null || ipA.Length != 4 || ipB.Length != 4 || mask.Length != 4) return false;
            for (int i = 0; i < 4; i++)
            {
                if ((ipA[i] & mask[i]) != (ipB[i] & mask[i])) return false;
            }
            return true;
        }

        // 直连物理网卡绕过 VPN（优先同网段物理网卡直连 + DontRoute，外网直连绑定带物理网关的主网卡，绝不把投屏/控制流量打进 VPN）
        private static TcpClient CreateDirectBypassVpnTcpClient(string targetIp)
        {
            try
            {
                IPAddress dstAddr;
                if (IPAddress.TryParse(targetIp, out dstAddr) && dstAddr.AddressFamily == AddressFamily.InterNetwork)
                {
                    byte[] dstBytes = dstAddr.GetAddressBytes();
                    IPAddress sameLanPhyIp = null;
                    IPAddress sameEasyTierIp = null;
                    IPAddress primaryPhyWanIp = null;
                    NetworkInterface[] nics = NetworkInterface.GetAllNetworkInterfaces();
                    for (int i = 0; i < nics.Length; i++)
                    {
                        NetworkInterface nic = nics[i];
                        if (nic.OperationalStatus != OperationalStatus.Up) continue;
                        string desc = ((nic.Name ?? "") + " " + (nic.Description ?? "")).ToLowerInvariant();
                        bool isEasyTier = desc.Contains("easytier");
                        bool isVpn = !isEasyTier && IsVpnOrVirtualAdapter(nic);
                        if (isVpn) continue;
                        IPInterfaceProperties props = nic.GetIPProperties();
                        bool hasV4Gateway = false;
                        try
                        {
                            for (int g = 0; g < props.GatewayAddresses.Count; g++)
                            {
                                IPAddress ga = props.GatewayAddresses[g].Address;
                                if (ga != null && ga.AddressFamily == AddressFamily.InterNetwork && !ga.Equals(IPAddress.Any))
                                {
                                    hasV4Gateway = true;
                                    break;
                                }
                            }
                        }
                        catch { }
                        for (int j = 0; j < props.UnicastAddresses.Count; j++)
                        {
                            UnicastIPAddressInformation ua = props.UnicastAddresses[j];
                            if (ua.Address.AddressFamily != AddressFamily.InterNetwork) continue;
                            byte[] locBytes = ua.Address.GetAddressBytes();
                            if (IsFakeIpRange(locBytes)) continue;
                            byte[] maskBytes = ua.IPv4Mask != null ? ua.IPv4Mask.GetAddressBytes() : new byte[] { 255, 255, 255, 0 };
                            if (IsSameSubnetV4(locBytes, dstBytes, maskBytes))
                            {
                                if (isEasyTier) sameEasyTierIp = ua.Address;
                                else sameLanPhyIp = ua.Address;
                            }
                            else if (!isEasyTier && hasV4Gateway && primaryPhyWanIp == null)
                            {
                                primaryPhyWanIp = ua.Address;
                            }
                        }
                    }
                    if (sameLanPhyIp != null)
                    {
                        TcpClient c = new TcpClient(new IPEndPoint(sameLanPhyIp, 0));
                        try { c.Client.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.DontRoute, true); } catch { }
                        return c;
                    }
                    if (sameEasyTierIp != null)
                    {
                        return new TcpClient(new IPEndPoint(sameEasyTierIp, 0));
                    }
                    if (primaryPhyWanIp != null)
                    {
                        return new TcpClient(new IPEndPoint(primaryPhyWanIp, 0));
                    }
                }
            }
            catch { }
            return new TcpClient();
        }

        private static HashSet<string> GetLocalLanIps()
        {
            HashSet<string> locals = new HashSet<string>();
            try
            {
                NetworkInterface[] nics = NetworkInterface.GetAllNetworkInterfaces();
                for (int i = 0; i < nics.Length; i++)
                {
                    NetworkInterface nic = nics[i];
                    if (nic.OperationalStatus != OperationalStatus.Up) continue;
                    if (IsVpnOrVirtualAdapter(nic)) continue;
                    IPInterfaceProperties props = nic.GetIPProperties();
                    for (int j = 0; j < props.UnicastAddresses.Count; j++)
                    {
                        UnicastIPAddressInformation ua = props.UnicastAddresses[j];
                        if (ua.Address.AddressFamily == AddressFamily.InterNetwork)
                        {
                            byte[] b = ua.Address.GetAddressBytes();
                            if (IsFakeIpRange(b)) continue;
                            locals.Add(ua.Address.ToString());
                        }
                    }
                }
            }
            catch { }
            return locals;
        }

        private void EnsurePhoneConnection(string ip, int port)
        {
            if (!appRunning || string.IsNullOrEmpty(ip) || ip == "127.0.0.1") return;
            if (port <= 0) port = DEFAULT_TCP_PORT;
            lock (sessionsLock)
            {
                if (phoneSessions.ContainsKey(ip) || connectingIps.Contains(ip)) return;
                connectingIps.Add(ip);
            }
            Thread t = new Thread(new ThreadStart(delegate { PhoneControlWorker(ip, port); }));
            t.IsBackground = true;
            t.Start();
        }

        private void UdpDiscoveryWorker()
        {
            UdpClient udp = null;
            try
            {
                udp = new UdpClient();
                udp.Client.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true);
                udp.Client.Bind(new IPEndPoint(IPAddress.Any, UDP_DISCOVERY_PORT));
                udp.EnableBroadcast = true;
                udp.Client.ReceiveTimeout = 1200;
            }
            catch
            {
                try
                {
                    udp = new UdpClient(0);
                    udp.EnableBroadcast = true;
                    udp.Client.ReceiveTimeout = 1200;
                }
                catch { return; }
            }

            byte[] probe = Encoding.UTF8.GetBytes("POCKETHUB_INPUT_DISCOVER");
            Stopwatch bcastSw = Stopwatch.StartNew();
            long nextBcastMs = 0;

            while (appRunning)
            {
                // 即使已连接 1 台手机，仍每 2.2 秒持续广播发现，让第 2、3、4 台手机随时秒连！
                if (bcastSw.ElapsedMilliseconds >= nextBcastMs)
                {
                    nextBcastMs = bcastSw.ElapsedMilliseconds + 2200;
                    string pcLanIp = "";
                    foreach (string lip in GetLocalLanIps())
                    {
                        if (lip.StartsWith("192.168.")) { pcLanIp = lip; break; }
                        if (string.IsNullOrEmpty(pcLanIp)) pcLanIp = lip;
                    }
                    byte[] pcHere = (!string.IsNullOrEmpty(pcLanIp) && pcLanIp != "127.0.0.1")
                        ? Encoding.UTF8.GetBytes("POCKETHUB_PC_HERE|" + pcLanIp + "|8098")
                        : null;
                    List<IPAddress> bcasts = GetLanBroadcastAddresses();
                    for (int i = 0; i < bcasts.Count; i++)
                    {
                        try { udp.Send(probe, probe.Length, new IPEndPoint(bcasts[i], UDP_DISCOVERY_PORT)); } catch { }
                        if (pcHere != null)
                        {
                            try { udp.Send(pcHere, pcHere.Length, new IPEndPoint(bcasts[i], UDP_DISCOVERY_PORT)); } catch { }
                        }
                    }
                }
                try
                {
                    IPEndPoint remote = new IPEndPoint(IPAddress.Any, 0);
                    byte[] data = udp.Receive(ref remote);
                    string msg = Encoding.UTF8.GetString(data).Trim();
                    if (msg.StartsWith("POCKETHUB_INPUT_HOST|"))
                    {
                        string[] parts = msg.Split('|');
                        if (parts.Length >= 3)
                        {
                            string foundIp = parts[1].Trim();
                            if (string.IsNullOrEmpty(foundIp) || foundIp == "127.0.0.1")
                            {
                                foundIp = remote.Address.ToString();
                            }
                            int foundPort = DEFAULT_TCP_PORT;
                            int.TryParse(parts[2].Trim(), out foundPort);
                            if (!string.IsNullOrEmpty(foundIp) && foundIp != "127.0.0.1")
                            {
                                EnsurePhoneConnection(foundIp, foundPort);
                            }
                        }
                    }
                }
                catch { }
            }
            try { udp.Close(); } catch { }
        }

        private static bool IsPrivateLanIp(byte[] b)
        {
            if (b == null || b.Length != 4) return false;
            if (b[0] == 192 && b[1] == 168) return true;
            if (b[0] == 10) return true;
            if (b[0] == 172 && b[1] >= 16 && b[1] <= 31) return true;
            return false;
        }

        private static List<IPAddress> GetLanBroadcastAddresses()
        {
            List<IPAddress> list = new List<IPAddress>();
            HashSet<string> seen = new HashSet<string>();
            try
            {
                NetworkInterface[] nics = NetworkInterface.GetAllNetworkInterfaces();
                for (int i = 0; i < nics.Length; i++)
                {
                    NetworkInterface nic = nics[i];
                    if (nic.OperationalStatus != OperationalStatus.Up) continue;
                    if (IsVpnOrVirtualAdapter(nic)) continue;
                    IPInterfaceProperties props = nic.GetIPProperties();
                    for (int j = 0; j < props.UnicastAddresses.Count; j++)
                    {
                        UnicastIPAddressInformation ua = props.UnicastAddresses[j];
                        if (ua.Address.AddressFamily != AddressFamily.InterNetwork) continue;
                        byte[] ipBytes = ua.Address.GetAddressBytes();
                        if (!IsPrivateLanIp(ipBytes)) continue;
                        byte[] maskBytes = ua.IPv4Mask != null ? ua.IPv4Mask.GetAddressBytes() : new byte[] { 255, 255, 255, 0 };
                        byte[] bcastBytes = new byte[4];
                        for (int k = 0; k < 4; k++) bcastBytes[k] = (byte)(ipBytes[k] | (~maskBytes[k]));
                        IPAddress bcastAddr = new IPAddress(bcastBytes);
                        if (seen.Add(bcastAddr.ToString())) list.Add(bcastAddr);
                    }
                }
            }
            catch { }
            if (seen.Add("255.255.255.255")) list.Add(IPAddress.Broadcast);
            return list;
        }

        private static List<string> GetLanSubnetPrefixes()
        {
            List<string> prefixes = new List<string>();
            HashSet<string> seen = new HashSet<string>();
            try
            {
                NetworkInterface[] nics = NetworkInterface.GetAllNetworkInterfaces();
                for (int i = 0; i < nics.Length; i++)
                {
                    NetworkInterface nic = nics[i];
                    if (nic.OperationalStatus != OperationalStatus.Up) continue;
                    if (IsVpnOrVirtualAdapter(nic)) continue;
                    IPInterfaceProperties props = nic.GetIPProperties();
                    for (int j = 0; j < props.UnicastAddresses.Count; j++)
                    {
                        UnicastIPAddressInformation ua = props.UnicastAddresses[j];
                        if (ua.Address.AddressFamily != AddressFamily.InterNetwork) continue;
                        byte[] b = ua.Address.GetAddressBytes();
                        if (!IsPrivateLanIp(b)) continue;
                        string prefix = b[0] + "." + b[1] + "." + b[2] + ".";
                        if (seen.Add(prefix)) prefixes.Add(prefix);
                    }
                }
            }
            catch { }
            return prefixes;
        }

        // 持续扫描局域网 /24 的 8099 端口（即使已连 1 台也会跳过已连 IP 继续发现新手机，彻底支持多台同时打开秒连）
        private void LanSubnetScannerWorker()
        {
            while (appRunning)
            {
                int connCount = 0;
                lock (sessionsLock) { connCount = phoneSessions.Count; }
                // 已连线时采用低频温和发现（22秒一次、每次仅16并发），绝不冲击路由器造成延迟飙升；未连线时 5 秒快速发现
                Thread.Sleep(connCount >= 2 ? 22000 : (connCount == 1 ? 8000 : 4000));
                if (!appRunning) break;
                if (connCount >= 6) continue;
                HashSet<string> localIps = GetLocalLanIps();
                // 优先极速直连三台固定静态 IP 手机（华为 .202 / OPPO .200 / 联想A278t .201）
                string[] fixedPhones = new string[] { "192.168.5.202", "192.168.5.200", "192.168.5.201" };
                for (int fp = 0; fp < fixedPhones.Length && appRunning; fp++)
                {
                    string fip = fixedPhones[fp];
                    if (localIps.Contains(fip)) continue;
                    bool alreadyConn = false;
                    lock (sessionsLock)
                    {
                        alreadyConn = phoneSessions.ContainsKey(fip) || connectingIps.Contains(fip);
                    }
                    if (!alreadyConn)
                    {
                        try
                        {
                            TcpClient fc = CreateDirectBypassVpnTcpClient(fip);
                            IAsyncResult far = fc.BeginConnect(fip, DEFAULT_TCP_PORT, null, null);
                            if (far.AsyncWaitHandle.WaitOne(180))
                            {
                                fc.EndConnect(far);
                                fc.Close();
                                EnsurePhoneConnection(fip, DEFAULT_TCP_PORT);
                            }
                            else
                            {
                                try { fc.Close(); } catch { }
                            }
                        }
                        catch { }
                    }
                }
                List<string> prefixes = GetLanSubnetPrefixes();
                // 把历史连过的其他路由器网段也加入发现列表（兼容多路由器 8 个 Wi-Fi 切换）
                lock (sessionsLock)
                {
                    for (int k = 0; k < knownIps.Count; k++)
                    {
                        string[] segs = knownIps[k].Split('.');
                        if (segs.Length == 4)
                        {
                            string pref = segs[0] + "." + segs[1] + "." + segs[2] + ".";
                            if (!prefixes.Contains(pref)) prefixes.Add(pref);
                        }
                    }
                }
                for (int p = 0; p < prefixes.Count && appRunning; p++)
                {
                    string prefix = prefixes[p];
                    for (int batchStart = 1; batchStart <= 254 && appRunning; batchStart += 16)
                    {
                        int batchEnd = Math.Min(254, batchStart + 15);
                        List<TcpClient> probes = new List<TcpClient>();
                        List<IAsyncResult> handles = new List<IAsyncResult>();
                        List<string> ips = new List<string>();
                        for (int host = batchStart; host <= batchEnd; host++)
                        {
                            string candidate = prefix + host;
                            if (localIps.Contains(candidate)) continue;
                            bool already = false;
                            lock (sessionsLock)
                            {
                                already = phoneSessions.ContainsKey(candidate) || connectingIps.Contains(candidate);
                            }
                            if (already) continue;
                            try
                            {
                                TcpClient c = CreateDirectBypassVpnTcpClient(candidate);
                                IAsyncResult ar = c.BeginConnect(candidate, DEFAULT_TCP_PORT, null, null);
                                probes.Add(c);
                                handles.Add(ar);
                                ips.Add(candidate);
                            }
                            catch { }
                        }
                        if (probes.Count == 0) continue;
                        Thread.Sleep(280);
                        for (int idx = 0; idx < probes.Count; idx++)
                        {
                            TcpClient c = probes[idx];
                            IAsyncResult ar = handles[idx];
                            string candidate = ips[idx];
                            bool hit = false;
                            try
                            {
                                if (ar.IsCompleted)
                                {
                                    c.EndConnect(ar);
                                    if (c.Connected) hit = true;
                                }
                            }
                            catch { }
                            try { c.Close(); } catch { }
                            if (hit)
                            {
                                EnsurePhoneConnection(candidate, DEFAULT_TCP_PORT);
                            }
                        }
                    }
                }
            }
        }

        // 定时重连历史连接过的全部手机（支持多台手机同时息屏唤醒秒回连）
        private void TcpClientWorker()
        {
            while (appRunning)
            {
                try
                {
                    List<string> ips;
                    lock (sessionsLock)
                    {
                        ips = new List<string>(knownIps);
                    }
                    for (int i = 0; i < ips.Count && appRunning; i++)
                    {
                        EnsurePhoneConnection(ips[i], DEFAULT_TCP_PORT);
                    }
                }
                catch { }
                Thread.Sleep(2500);
            }
        }

        private static int lastScrollActivateTick = 0;
        private readonly AutoResetEvent streamCaptureWake = new AutoResetEvent(false);
        private int forceKeyframeFlag = 0;
        private readonly object streamRoiLock = new object();
        private bool streamRoiActive = false;
        private double streamRoiL = 0.0, streamRoiT = 0.0, streamRoiR = 1.0, streamRoiB = 1.0;
        private long streamFocusHwndVal = 0L;
        private readonly object streamBoundsLock = new object();
        private Rectangle activeStreamBounds = Rectangle.Empty;

        private void MapStreamAbsToScreen(ref double nx, ref double ny)
        {
            if (streamFocusHwndVal == 0L) return;
            Rectangle wb;
            lock (streamBoundsLock) { wb = activeStreamBounds; }
            if (wb.Width <= 0 || wb.Height <= 0) return;
            Rectangle sb = Screen.PrimaryScreen.Bounds;
            if (sb.Width <= 0 || sb.Height <= 0) return;
            if (nx < 0.0) nx = 0.0; else if (nx > 1.0) nx = 1.0;
            if (ny < 0.0) ny = 0.0; else if (ny > 1.0) ny = 1.0;
            double absX = wb.Left + nx * wb.Width;
            double absY = wb.Top + ny * wb.Height;
            nx = (absX - sb.Left) / (double)sb.Width;
            ny = (absY - sb.Top) / (double)sb.Height;
        }

        private static bool IsLocalIpOnVpnAdapter(IPAddress localAddr, out bool anyVpnUp)
        {
            anyVpnUp = false;
            try
            {
                if (localAddr != null && localAddr.AddressFamily == AddressFamily.InterNetwork)
                {
                    if (IsFakeIpRange(localAddr.GetAddressBytes()))
                    {
                        anyVpnUp = true;
                        return true;
                    }
                }
                NetworkInterface[] nics = NetworkInterface.GetAllNetworkInterfaces();
                for (int i = 0; i < nics.Length; i++)
                {
                    NetworkInterface nic = nics[i];
                    if (nic.OperationalStatus != OperationalStatus.Up) continue;
                    string desc = ((nic.Name ?? "") + " " + (nic.Description ?? "")).ToLowerInvariant();
                    if (desc.Contains("easytier")) continue;
                    if (!IsVpnOrVirtualAdapter(nic)) continue;
                    // Real VPN/TUN adapter (exclude VMware/VirtualBox/WSL/Hyper-V/Loopback from VPN state flag)
                    bool isRealVpn = desc.Contains("clash") || desc.Contains("mihomo") || desc.Contains("sing-box") ||
                                     desc.Contains("wintun") || desc.Contains("tun") || desc.Contains("tap") ||
                                     desc.Contains("vpn") || desc.Contains("wireguard") || desc.Contains("v2ray") ||
                                     desc.Contains("nekoray") || desc.Contains("flclash") || desc.Contains("hiddify") ||
                                     desc.Contains("shadowsocks") || desc.Contains("letsvpn") || desc.Contains("quickq") ||
                                     desc.Contains("astrill") || desc.Contains("nord") || desc.Contains("proton") ||
                                     desc.Contains("mullvad") || desc.Contains("surge");
                    if (isRealVpn) anyVpnUp = true;
                    if (localAddr != null)
                    {
                        IPInterfaceProperties props = nic.GetIPProperties();
                        for (int j = 0; j < props.UnicastAddresses.Count; j++)
                        {
                            if (localAddr.Equals(props.UnicastAddresses[j].Address)) return true;
                        }
                    }
                }
            }
            catch { }
            return false;
        }

        // 每 1 秒巡检一次 VPN 线路状态：无论随时打开/关闭 VPN，一旦发现任何连接落到 VPN 虚拟网卡上，立即断开并强制重绑物理网卡！
        private void VpnRouteWatchdogWorker()
        {
            bool prevVpnUp = false;
            while (appRunning)
            {
                try
                {
                    bool anyVpnUp;
                    IsLocalIpOnVpnAdapter(null, out anyVpnUp);
                    bool vpnToggled = (anyVpnUp != prevVpnUp);
                    prevVpnUp = anyVpnUp;

                    List<PhoneSession> all = GetActiveSessionsSnapshot();
                    for (int i = 0; i < all.Count; i++)
                    {
                        PhoneSession s = all[i];
                        if (!s.Alive) continue;
                        TcpClient sc = s.StreamClient;
                        if (sc != null)
                        {
                            try
                            {
                                IPEndPoint lep = sc.Client != null ? (sc.Client.LocalEndPoint as IPEndPoint) : null;
                                if (lep != null)
                                {
                                    bool dummy;
                                    bool onVpn = IsLocalIpOnVpnAdapter(lep.Address, out dummy);
                                    if (onVpn || (vpnToggled && anyVpnUp && !IsLocalIpPhysicalNic(lep.Address)))
                                    {
                                        try { sc.Close(); } catch { }
                                    }
                                }
                            }
                            catch { }
                        }
                    }
                }
                catch { }
                Thread.Sleep(1000);
            }
        }

        private static bool IsLocalIpPhysicalNic(IPAddress localAddr)
        {
            if (localAddr == null) return false;
            try
            {
                NetworkInterface[] nics = NetworkInterface.GetAllNetworkInterfaces();
                for (int i = 0; i < nics.Length; i++)
                {
                    NetworkInterface nic = nics[i];
                    if (nic.OperationalStatus != OperationalStatus.Up) continue;
                    string desc = ((nic.Name ?? "") + " " + (nic.Description ?? "")).ToLowerInvariant();
                    if (!desc.Contains("easytier") && IsVpnOrVirtualAdapter(nic)) continue;
                    IPInterfaceProperties props = nic.GetIPProperties();
                    for (int j = 0; j < props.UnicastAddresses.Count; j++)
                    {
                        if (localAddr.Equals(props.UnicastAddresses[j].Address)) return true;
                    }
                }
            }
            catch { }
            return false;
        }

        private static bool TryFastParseDoubleField(string line, string keyToken, out double val)
        {
            val = 0.0;
            int idx = line.IndexOf(keyToken, StringComparison.Ordinal);
            if (idx < 0) return false;
            int p = idx + keyToken.Length;
            int n = line.Length;
            while (p < n && (line[p] == ' ' || line[p] == ':')) p++;
            bool neg = false;
            if (p < n && line[p] == '-') { neg = true; p++; }
            if (p >= n || ((line[p] < '0' || line[p] > '9') && line[p] != '.')) return false;
            double acc = 0.0;
            while (p < n && line[p] >= '0' && line[p] <= '9')
            {
                acc = acc * 10.0 + (line[p] - '0');
                p++;
            }
            if (p < n && line[p] == '.')
            {
                p++;
                double div = 10.0;
                while (p < n && line[p] >= '0' && line[p] <= '9')
                {
                    acc += (line[p] - '0') / div;
                    div *= 10.0;
                    p++;
                }
            }
            val = neg ? -acc : acc;
            return true;
        }

        private static bool TryFastParseLongField(string line, string keyToken, out long val)
        {
            val = 0;
            int idx = line.IndexOf(keyToken, StringComparison.Ordinal);
            if (idx < 0) return false;
            int p = idx + keyToken.Length;
            int n = line.Length;
            while (p < n && (line[p] == ' ' || line[p] == ':')) p++;
            bool neg = false;
            if (p < n && line[p] == '-') { neg = true; p++; }
            if (p >= n || line[p] < '0' || line[p] > '9') return false;
            long acc = 0;
            while (p < n && line[p] >= '0' && line[p] <= '9')
            {
                acc = acc * 10 + (line[p] - '0');
                p++;
            }
            val = neg ? -acc : acc;
            return true;
        }

        // =========================================================================
        // 内置 8787 极简AI 免 Termux 局域网 HTTPS 中转桥 + 真流式 SSE + OTA 代理 + 24h 剪贴板
        // =========================================================================
        private readonly object aiClipLock = new object();
        private readonly List<KeyValuePair<long, string>> aiClipList = new List<KeyValuePair<long, string>>();

        private void RetroAiRelayServerWorker()
        {
            TcpListener listener = null;
            try
            {
                try { ServicePointManager.SecurityProtocol = (SecurityProtocolType)3072 | SecurityProtocolType.Tls12 | SecurityProtocolType.Tls11 | SecurityProtocolType.Tls; } catch { }
                listener = new TcpListener(IPAddress.Any, 8787);
                listener.Start();
                while (appRunning)
                {
                    TcpClient client = listener.AcceptTcpClient();
                    TcpClient captured = client;
                    Thread t = new Thread(new ThreadStart(delegate { HandleRetroAiRelayClient(captured); }));
                    t.IsBackground = true;
                    t.Start();
                }
            }
            catch { }
            finally
            {
                try { if (listener != null) listener.Stop(); } catch { }
            }
        }

        private static string ReadHttpLineAscii(Stream s)
        {
            MemoryStream ms = new MemoryStream();
            int prev = -1;
            while (true)
            {
                int b = s.ReadByte();
                if (b < 0)
                {
                    if (ms.Length == 0) return null;
                    return Encoding.ASCII.GetString(ms.ToArray());
                }
                if (b == '\n')
                {
                    byte[] arr = ms.ToArray();
                    int len = (prev == '\r' && arr.Length > 0) ? arr.Length - 1 : arr.Length;
                    return Encoding.ASCII.GetString(arr, 0, len);
                }
                ms.WriteByte((byte)b);
                prev = b;
            }
        }

        private static byte[] ReadExactBytes(Stream s, int count)
        {
            if (count <= 0) return new byte[0];
            byte[] buf = new byte[count];
            int off = 0;
            while (off < count)
            {
                int n = s.Read(buf, off, count - off);
                if (n <= 0) break;
                off += n;
            }
            if (off == count) return buf;
            byte[] trimmed = new byte[off];
            Buffer.BlockCopy(buf, 0, trimmed, 0, off);
            return trimmed;
        }

        private static void WriteRelaySimple(Stream ns, int statusCode, string contentType, byte[] body)
        {
            string reason = (statusCode == 200) ? "OK" : ((statusCode == 502) ? "Bad Gateway" : "Status");
            string hdr = "HTTP/1.1 " + statusCode + " " + reason + "\r\n" +
                "Content-Type: " + contentType + "\r\n" +
                "Content-Length: " + body.Length + "\r\n" +
                "Connection: close\r\n\r\n";
            byte[] hb = Encoding.ASCII.GetBytes(hdr);
            ns.Write(hb, 0, hb.Length);
            if (body.Length > 0) ns.Write(body, 0, body.Length);
            ns.Flush();
        }

        private static string ResolveRelayUpstream(string reqPath, string targetHdr)
        {
            if (!string.IsNullOrEmpty(targetHdr))
            {
                string t = targetHdr.Trim();
                if (t.StartsWith("http://") || t.StartsWith("https://")) return t;
            }
            string baseUrl = "https://openminds.one/v1";
            if (reqPath.StartsWith("/v1/"))
            {
                return baseUrl.EndsWith("/v1") ? (baseUrl.Substring(0, baseUrl.Length - 3) + reqPath) : (baseUrl + reqPath);
            }
            if (reqPath == "/models" || reqPath.StartsWith("/models?")) return baseUrl + reqPath;
            if (reqPath.StartsWith("/chat/completions") || reqPath.StartsWith("/responses")) return baseUrl + reqPath;
            return baseUrl + "/responses";
        }

        private static string EscapeJsonStr(string s)
        {
            if (s == null) return "";
            return s.Replace("\\", "\\\\").Replace("\"", "\\\"").Replace("\r", "\\r").Replace("\n", "\\n").Replace("\t", "\\t");
        }

        private void HandleRetroAiRelayClient(TcpClient client)
        {
            try
            {
                client.ReceiveTimeout = 180000;
                client.SendTimeout = 180000;
                using (NetworkStream ns = client.GetStream())
                {
                    BufferedStream bs = new BufferedStream(ns, 16384);
                    string reqLine = ReadHttpLineAscii(bs);
                    if (string.IsNullOrEmpty(reqLine)) return;
                    string[] parts = reqLine.Trim().Split(' ');
                    if (parts.Length < 2) return;
                    string method = parts[0].ToUpperInvariant();
                    string path = parts[1];

                    Dictionary<string, string> headers = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
                    while (true)
                    {
                        string line = ReadHttpLineAscii(bs);
                        if (string.IsNullOrEmpty(line)) break;
                        int idx = line.IndexOf(':');
                        if (idx > 0)
                        {
                            headers[line.Substring(0, idx).Trim()] = line.Substring(idx + 1).Trim();
                        }
                    }

                    string expectHdr;
                    if (headers.TryGetValue("Expect", out expectHdr) && expectHdr.ToLowerInvariant().Contains("100-continue"))
                    {
                        byte[] cont = Encoding.ASCII.GetBytes("HTTP/1.1 100 Continue\r\n\r\n");
                        ns.Write(cont, 0, cont.Length);
                        ns.Flush();
                    }

                    int contentLen = 0;
                    string clStr;
                    if (headers.TryGetValue("Content-Length", out clStr)) int.TryParse(clStr, out contentLen);
                    byte[] body = (method == "POST" && contentLen > 0) ? ReadExactBytes(bs, contentLen) : new byte[0];

                    long nowMs = (long)(DateTime.UtcNow - new DateTime(1970, 1, 1, 0, 0, 0, DateTimeKind.Utc)).TotalMilliseconds;
                    lock (aiClipLock)
                    {
                        long cutoff = nowMs - 24L * 3600L * 1000L;
                        for (int i = aiClipList.Count - 1; i >= 0; i--)
                        {
                            if (aiClipList[i].Key < cutoff) aiClipList.RemoveAt(i);
                        }
                    }

                    if (method == "GET")
                    {
                        if (path.StartsWith("/retro_version.json"))
                        {
                            ProxyRelayOtaFile(ns, "retro_version.json", "application/json; charset=utf-8");
                            return;
                        }
                        if (path.StartsWith("/ota_apk"))
                        {
                            string fname = "RetroAi-Android2.3.apk";
                            string lp = path.ToLowerInvariant();
                            if (lp.Contains("target=retroclock")) fname = "RetroClock-Android2.3.apk";
                            else if (lp.Contains("target=retroupdater")) fname = "RetroUpdater-Android2.3.apk";
                            ProxyRelayOtaFile(ns, fname, "application/vnd.android.package-archive");
                            return;
                        }
                        if (path.StartsWith("/clip"))
                        {
                            StringBuilder sb = new StringBuilder("[");
                            lock (aiClipLock)
                            {
                                for (int i = 0; i < aiClipList.Count; i++)
                                {
                                    if (i > 0) sb.Append(",");
                                    sb.Append("{\"id\":\"").Append(aiClipList[i].Key).Append("\",\"text\":\"")
                                      .Append(EscapeJsonStr(aiClipList[i].Value)).Append("\",\"ts\":")
                                      .Append((aiClipList[i].Key / 1000.0).ToString("0.###", System.Globalization.CultureInfo.InvariantCulture))
                                      .Append("}");
                                }
                            }
                            sb.Append("]");
                            WriteRelaySimple(ns, 200, "application/json; charset=utf-8", Encoding.UTF8.GetBytes(sb.ToString()));
                            return;
                        }
                        string targetHdrGet = null;
                        headers.TryGetValue("X-Target-Url", out targetHdrGet);
                        if (path.StartsWith("/v1/models") || path.StartsWith("/models") || !string.IsNullOrEmpty(targetHdrGet))
                        {
                            ProxyRelayUpstream(ns, "GET", ResolveRelayUpstream(path, targetHdrGet), headers, null);
                            return;
                        }
                        StringBuilder html = new StringBuilder();
                        html.Append("<!doctype html><html><head><meta charset=\"utf-8\"><title>极客中枢(电脑端) 8787 剪贴板</title>");
                        html.Append("<style>body{background:#0f172a;color:#e2e8f0;font-family:sans-serif;max-width:640px;margin:20px auto;padding:0 14px;}");
                        html.Append("textarea{width:100%;height:90px;background:#1e293b;color:#fff;border:1px solid #334155;border-radius:8px;padding:10px;}");
                        html.Append("button{background:#0d9488;color:#fff;border:none;border-radius:8px;padding:9px 16px;margin-top:8px;cursor:pointer;}");
                        html.Append(".c{background:#1e293b;padding:10px;border-radius:8px;margin-top:8px;word-break:break-all;}</style></head><body>");
                        html.Append("<h3>极客中枢(电脑端) 内置免Termux中转 (:8787)</h3>");
                        html.Append("<textarea id=\"t\" placeholder=\"粘贴密钥/文字，小破手机点「剪贴板」自动同步...\"></textarea>");
                        html.Append("<button onclick=\"fetch('/clip',{method:'POST',body:t.value}).then(()=>location.reload())\">上传到剪贴板</button>");
                        lock (aiClipLock)
                        {
                            for (int i = 0; i < aiClipList.Count; i++)
                            {
                                string safe = aiClipList[i].Value.Replace("&", "&amp;").Replace("<", "&lt;").Replace(">", "&gt;");
                                html.Append("<div class='c'>").Append(safe).Append("</div>");
                            }
                        }
                        html.Append("</body></html>");
                        WriteRelaySimple(ns, 200, "text/html; charset=utf-8", Encoding.UTF8.GetBytes(html.ToString()));
                        return;
                    }

                    if (method == "POST")
                    {
                        if (path.StartsWith("/clip"))
                        {
                            string txt = Encoding.UTF8.GetString(body).Trim();
                            if (!string.IsNullOrEmpty(txt))
                            {
                                lock (aiClipLock)
                                {
                                    aiClipList.Insert(0, new KeyValuePair<long, string>(nowMs, txt));
                                    if (aiClipList.Count > 40) aiClipList.RemoveRange(40, aiClipList.Count - 40);
                                }
                            }
                            WriteRelaySimple(ns, 200, "text/plain; charset=utf-8", Encoding.UTF8.GetBytes("OK"));
                            return;
                        }
                        string authHdr = "";
                        headers.TryGetValue("Authorization", out authHdr);
                        if (authHdr == null) authHdr = "";
                        string targetHdrPost = null;
                        headers.TryGetValue("X-Target-Url", out targetHdrPost);
                        string targetUrl;
                        if (path.StartsWith("/voice"))
                        {
                            targetUrl = authHdr.Contains("gsk_")
                                ? "https://api.groq.com/openai/v1/audio/transcriptions"
                                : "https://api.siliconflow.cn/v1/audio/transcriptions";
                        }
                        else
                        {
                            targetUrl = ResolveRelayUpstream(path, targetHdrPost);
                        }
                        ProxyRelayUpstream(ns, "POST", targetUrl, headers, body);
                        return;
                    }

                    WriteRelaySimple(ns, 404, "text/plain; charset=utf-8", Encoding.UTF8.GetBytes("Not Found"));
                }
            }
            catch { }
            finally
            {
                try { client.Close(); } catch { }
            }
        }

        private static void ProxyRelayOtaFile(Stream ns, string filename, string contentType)
        {
            string[] mirrors = new string[] { "https://gh-proxy.com/", "https://ghfast.top/", "" };
            string baseGh = "https://github.com/cc1106065-ops/pocket-hub/releases/latest/download/";
            string lastErr = "unknown";
            for (int i = 0; i < mirrors.Length; i++)
            {
                try
                {
                    HttpWebRequest req = (HttpWebRequest)WebRequest.Create(mirrors[i] + baseGh + filename);
                    req.Method = "GET";
                    req.Timeout = 60000;
                    req.ReadWriteTimeout = 60000;
                    req.UserAgent = "PocketHub-RetroAi-Relay/4.0.10";
                    using (HttpWebResponse resp = (HttpWebResponse)req.GetResponse())
                    using (Stream rs = resp.GetResponseStream())
                    {
                        StringBuilder hdr = new StringBuilder();
                        hdr.Append("HTTP/1.1 200 OK\r\n");
                        hdr.Append("Content-Type: ").Append(contentType).Append("\r\n");
                        if (resp.ContentLength >= 0) hdr.Append("Content-Length: ").Append(resp.ContentLength).Append("\r\n");
                        hdr.Append("Connection: close\r\n\r\n");
                        byte[] hb = Encoding.ASCII.GetBytes(hdr.ToString());
                        ns.Write(hb, 0, hb.Length);
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = rs.Read(buf, 0, buf.Length)) > 0)
                        {
                            ns.Write(buf, 0, n);
                        }
                        ns.Flush();
                        return;
                    }
                }
                catch (Exception ex)
                {
                    lastErr = ex.Message;
                }
            }
            WriteRelaySimple(ns, 502, "text/plain; charset=utf-8", Encoding.UTF8.GetBytes("OTA proxy failed: " + lastErr));
        }

        private static void ProxyRelayUpstream(Stream ns, string method, string targetUrl, Dictionary<string, string> reqHeaders, byte[] body)
        {
            try
            {
                HttpWebRequest req = (HttpWebRequest)WebRequest.Create(targetUrl);
                req.Method = method;
                req.Timeout = 180000;
                req.ReadWriteTimeout = 180000;
                req.UserAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/124.0.0.0 Safari/537.36";
                string acceptHdr = "application/json";
                string tmpAcc;
                if (reqHeaders.TryGetValue("Accept", out tmpAcc) && !string.IsNullOrEmpty(tmpAcc)) acceptHdr = tmpAcc;
                req.Accept = acceptHdr;
                string authHdr;
                if (reqHeaders.TryGetValue("Authorization", out authHdr) && !string.IsNullOrEmpty(authHdr))
                {
                    req.Headers["Authorization"] = authHdr;
                }
                if (method == "POST")
                {
                    string ctype = "application/json";
                    string tmpCt;
                    if (reqHeaders.TryGetValue("Content-Type", out tmpCt) && !string.IsNullOrEmpty(tmpCt)) ctype = tmpCt;
                    req.ContentType = ctype;
                    if (body != null)
                    {
                        req.ContentLength = body.Length;
                        using (Stream os = req.GetRequestStream())
                        {
                            os.Write(body, 0, body.Length);
                        }
                    }
                }
                using (HttpWebResponse resp = (HttpWebResponse)req.GetResponse())
                using (Stream rs = resp.GetResponseStream())
                {
                    int code = (int)resp.StatusCode;
                    string rct = string.IsNullOrEmpty(resp.ContentType) ? "application/json" : resp.ContentType;
                    bool isSse = rct.ToLowerInvariant().Contains("text/event-stream") || acceptHdr.ToLowerInvariant().Contains("text/event-stream");
                    if (isSse && code >= 200 && code < 300)
                    {
                        string hdr = "HTTP/1.1 " + code + " OK\r\n" +
                            "Content-Type: " + rct + "\r\n" +
                            "Cache-Control: no-cache\r\n" +
                            "Connection: close\r\n\r\n";
                        byte[] hb = Encoding.ASCII.GetBytes(hdr);
                        ns.Write(hb, 0, hb.Length);
                        ns.Flush();
                        byte[] buf = new byte[1024];
                        int n;
                        while ((n = rs.Read(buf, 0, buf.Length)) > 0)
                        {
                            ns.Write(buf, 0, n);
                            ns.Flush();
                        }
                        return;
                    }
                    MemoryStream ms = new MemoryStream();
                    byte[] rbuf = new byte[16384];
                    int rn;
                    while ((rn = rs.Read(rbuf, 0, rbuf.Length)) > 0) ms.Write(rbuf, 0, rn);
                    WriteRelaySimple(ns, code, rct, ms.ToArray());
                }
            }
            catch (WebException wex)
            {
                if (wex.Response is HttpWebResponse)
                {
                    using (HttpWebResponse er = (HttpWebResponse)wex.Response)
                    using (Stream es = er.GetResponseStream())
                    {
                        MemoryStream ms = new MemoryStream();
                        if (es != null)
                        {
                            byte[] eb = new byte[8192];
                            int en;
                            while ((en = es.Read(eb, 0, eb.Length)) > 0) ms.Write(eb, 0, en);
                        }
                        WriteRelaySimple(ns, (int)er.StatusCode, "application/json", ms.ToArray());
                    }
                }
                else
                {
                    WriteRelaySimple(ns, 502, "text/plain; charset=utf-8", Encoding.UTF8.GetBytes(wex.Message));
                }
            }
            catch (Exception ex)
            {
                WriteRelaySimple(ns, 502, "text/plain; charset=utf-8", Encoding.UTF8.GetBytes(ex.Message));
            }
        }

        // 内置 HTTP 8097 拉取服务：跨路由器 NAT / 流量穿透时，手机可主动拉取 version 与 APK，不依赖电脑反连手机 8088！
        private void OtaHttpPullServerWorker()
        {
            TcpListener listener = null;
            try
            {
                listener = new TcpListener(IPAddress.Any, 8097);
                listener.Server.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true);
                listener.Start(16);
                while (appRunning)
                {
                    TcpClient cli = null;
                    try { cli = listener.AcceptTcpClient(); } catch { if (!appRunning) break; Thread.Sleep(200); continue; }
                    if (cli == null) continue;
                    TcpClient captured = cli;
                    Thread t = new Thread(new ThreadStart(delegate { HandleOtaHttpPullClient(captured); }));
                    t.IsBackground = true;
                    t.Start();
                }
            }
            catch { }
            finally
            {
                if (listener != null) { try { listener.Stop(); } catch { } }
            }
        }

        private void HandleOtaHttpPullClient(TcpClient cli)
        {
            try
            {
                cli.ReceiveTimeout = 8000;
                cli.SendTimeout = 60000;
                using (NetworkStream ns = cli.GetStream())
                {
                    StreamReader sr = new StreamReader(ns, Encoding.ASCII);
                    string reqLine = sr.ReadLine();
                    if (string.IsNullOrEmpty(reqLine)) return;
                    string line;
                    while (!string.IsNullOrEmpty(line = sr.ReadLine())) { }

                    string[] parts = reqLine.Split(' ');
                    string path = parts.Length >= 2 ? parts[1] : "/";
                    ServicePointManager.SecurityProtocol = (SecurityProtocolType)3072 | SecurityProtocolType.Tls;

                    string body = DownloadStringWithFallback(LEGACY_VERSION_JSON_MIRROR, LEGACY_VERSION_JSON_MIRROR2);
                    if (string.IsNullOrEmpty(body)) body = DownloadStringWithFallback(LEGACY_VERSION_JSON_DIRECT, LEGACY_VERSION_JSON_MIRROR);
                    if (string.IsNullOrEmpty(body))
                    {
                        byte[] err = Encoding.UTF8.GetBytes("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
                        ns.Write(err, 0, err.Length);
                        return;
                    }

                    if (path.StartsWith("/retro_version.json", StringComparison.OrdinalIgnoreCase))
                    {
                        byte[] jb = Encoding.UTF8.GetBytes(body);
                        byte[] hdr = Encoding.ASCII.GetBytes("HTTP/1.1 200 OK\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: " + jb.Length + "\r\nConnection: close\r\n\r\n");
                        ns.Write(hdr, 0, hdr.Length);
                        ns.Write(jb, 0, jb.Length);
                        return;
                    }

                    if (path.StartsWith("/ota_apk", StringComparison.OrdinalIgnoreCase))
                    {
                        string target = "";
                        int qIdx = path.IndexOf("target=");
                        if (qIdx >= 0)
                        {
                            target = path.Substring(qIdx + 7);
                            int amp = target.IndexOf('&');
                            if (amp >= 0) target = target.Substring(0, amp);
                        }
                        JavaScriptSerializer json = new JavaScriptSerializer();
                        Dictionary<string, object> obj = json.Deserialize<Dictionary<string, object>>(body);
                        string apkUrl = (obj != null && obj.ContainsKey("apkUrl")) ? Convert.ToString(obj["apkUrl"]) : "";
                        if (obj != null)
                        {
                            if (string.Equals(target, "retroai", StringComparison.OrdinalIgnoreCase) && obj.ContainsKey("retroAiApkUrl"))
                                apkUrl = Convert.ToString(obj["retroAiApkUrl"]);
                            else if (string.Equals(target, "retroclock", StringComparison.OrdinalIgnoreCase) && obj.ContainsKey("retroClockApkUrl"))
                                apkUrl = Convert.ToString(obj["retroClockApkUrl"]);
                            else if (string.Equals(target, "retroupdater", StringComparison.OrdinalIgnoreCase) && obj.ContainsKey("retroUpdaterApkUrl"))
                                apkUrl = Convert.ToString(obj["retroUpdaterApkUrl"]);
                        }
                        byte[] apkBytes = string.IsNullOrEmpty(apkUrl) ? null : DownloadBytesWithFallback(
                            "https://gh-proxy.com/" + apkUrl,
                            "https://ghfast.top/" + apkUrl,
                            apkUrl
                        );
                        if (apkBytes == null || apkBytes.Length < 4096)
                        {
                            byte[] err = Encoding.UTF8.GetBytes("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
                            ns.Write(err, 0, err.Length);
                            return;
                        }
                        byte[] hdr = Encoding.ASCII.GetBytes("HTTP/1.1 200 OK\r\nContent-Type: application/vnd.android.package-archive\r\nContent-Length: " + apkBytes.Length + "\r\nConnection: close\r\n\r\n");
                        ns.Write(hdr, 0, hdr.Length);
                        ns.Write(apkBytes, 0, apkBytes.Length);
                        AppendPreview("[老手机已通过 8097 跨网拉取 " + (string.IsNullOrEmpty(target) ? "apk" : target) + " (" + (apkBytes.Length / 1024) + " KB)]\r\n");
                        return;
                    }

                    byte[] nf = Encoding.UTF8.GetBytes("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
                    ns.Write(nf, 0, nf.Length);
                }
            }
            catch { }
            finally { try { cli.Close(); } catch { } }
        }

        // 反向 TCP 监听端口 8098：当手机连到家中二级/级联路由器（跨网段 NAT）时，手机可主动反向直连电脑！
        private void ReverseTcpServerWorker()
        {
            TcpListener listener = null;
            try
            {
                listener = new TcpListener(IPAddress.Any, 8098);
                listener.Server.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true);
                listener.Start(16);
                while (appRunning)
                {
                    TcpClient incoming = null;
                    try { incoming = listener.AcceptTcpClient(); } catch { if (!appRunning) break; Thread.Sleep(200); continue; }
                    if (incoming == null) continue;
                    TcpClient captured = incoming;
                    Thread t = new Thread(new ThreadStart(delegate
                    {
                        string rip = "phone";
                        try
                        {
                            IPEndPoint rep = captured.Client.RemoteEndPoint as IPEndPoint;
                            if (rep != null) rip = rep.Address.ToString();
                        }
                        catch { }
                        PhoneControlWorkerWithClient(rip, DEFAULT_TCP_PORT, captured);
                    }));
                    t.IsBackground = true;
                    t.Start();
                }
            }
            catch { }
            finally
            {
                if (listener != null) { try { listener.Stop(); } catch { } }
            }
        }

        private void PhoneControlWorker(string ip, int port)
        {
            TcpClient client = null;
            try
            {
                client = CreateDirectBypassVpnTcpClient(ip);
                client.NoDelay = true;
                IAsyncResult ar = client.BeginConnect(ip, port, null, null);
                if (!ar.AsyncWaitHandle.WaitOne(2200, false))
                {
                    try { client.Close(); } catch { }
                    lock (sessionsLock) { connectingIps.Remove(ip); }
                    return;
                }
                client.EndConnect(ar);
            }
            catch
            {
                if (client != null) { try { client.Close(); } catch { } }
                lock (sessionsLock) { connectingIps.Remove(ip); }
                return;
            }
            PhoneControlWorkerWithClient(ip, port, client);
        }

        private void PhoneControlWorkerWithClient(string ip, int port, TcpClient client)
        {
            JavaScriptSerializer json = new JavaScriptSerializer();
            PhoneSession session = null;
            try
            {
                client.NoDelay = true;

                NetworkStream stream = client.GetStream();
                stream.ReadTimeout = 12000;
                stream.WriteTimeout = 1500;
                StreamReader reader = new StreamReader(stream, Encoding.UTF8);
                StreamWriter writer = new StreamWriter(stream, new UTF8Encoding(false));
                writer.AutoFlush = true;

                session = new PhoneSession(ip, port);
                session.Client = client;
                session.Writer = writer;
                session.StartAsyncSender();

                lock (sessionsLock)
                {
                    connectingIps.Remove(ip);
                    PhoneSession old;
                    if (phoneSessions.TryGetValue(ip, out old))
                    {
                        old.CloseAll();
                    }
                    phoneSessions[ip] = session;
                }
                SaveIpConfig(ip);
                UpdateConnectedStatusUi();
                SendInitialStateToSession(session);

                while (appRunning && session.Alive && client.Connected)
                {
                    string line = reader.ReadLine();
                    if (line == null) break;
                    line = line.Trim();
                    if (line.Length == 0) continue;

                    // 零分配极速直通路径（rtt_ping / ping / scroll / mouse_move rel），5+ 台手机并发也 < 0.1ms 无卡顿
                    if (line.IndexOf("\"rtt_ping\"", StringComparison.Ordinal) >= 0)
                    {
                        long tsFast;
                        if (TryFastParseLongField(line, "\"ts\"", out tsFast))
                        {
                            if (!session.TrySendLine("{\"type\":\"rtt_pong\",\"ts\":" + tsFast + "}")) break;
                            continue;
                        }
                    }
                    else if (line.IndexOf("\"type\":\"ping\"", StringComparison.Ordinal) >= 0)
                    {
                        if (!session.TrySendLine("{\"type\":\"pong\"}")) break;
                        continue;
                    }
                    else if (line.IndexOf("\"type\":\"scroll\"", StringComparison.Ordinal) >= 0)
                    {
                        if (syncPaused) continue;
                        long dyFast;
                        if (TryFastParseLongField(line, "\"dy\"", out dyFast))
                        {
                            bool actFast = line.IndexOf("\"activate\":true", StringComparison.Ordinal) >= 0;
                            lock (win32InputLock)
                            {
                                if (actFast || autoFocusUnderCursor)
                                {
                                    int nowTick = Environment.TickCount;
                                    if (unchecked(nowTick - lastScrollActivateTick) > 60)
                                    {
                                        lastScrollActivateTick = nowTick;
                                        ActivateWindowUnderCursorClean();
                                    }
                                }
                                Win32Input.SendMouseWheel((int)dyFast);
                            }
                            try { streamCaptureWake.Set(); } catch { }
                            continue;
                        }
                    }
                    else if (line.IndexOf("\"type\":\"mouse_move\"", StringComparison.Ordinal) >= 0 && line.IndexOf("\"abs\"", StringComparison.Ordinal) >= 0)
                    {
                        if (syncPaused) continue;
                        double nxFast, nyFast;
                        if (TryFastParseDoubleField(line, "\"nx\"", out nxFast) && TryFastParseDoubleField(line, "\"ny\"", out nyFast))
                        {
                            MapStreamAbsToScreen(ref nxFast, ref nyFast);
                            lock (win32InputLock)
                            {
                                Win32Input.SendMouseMoveAbs(nxFast, nyFast);
                                if (autoFocusUnderCursor)
                                {
                                    lastTouchMoveTick = Environment.TickCount;
                                }
                            }
                            continue;
                        }
                    }
                    else if (line.IndexOf("\"type\":\"mouse_move\"", StringComparison.Ordinal) >= 0 && line.IndexOf("\"rel\"", StringComparison.Ordinal) >= 0)
                    {
                        if (syncPaused) continue;
                        long dxFast, dyFast;
                        if (TryFastParseLongField(line, "\"dx\"", out dxFast) && TryFastParseLongField(line, "\"dy\"", out dyFast))
                        {
                            lock (win32InputLock)
                            {
                                Win32Input.SendMouseMoveRel((int)dxFast, (int)dyFast);
                                if (autoFocusUnderCursor)
                                {
                                    lastTouchMoveTick = Environment.TickCount;
                                }
                            }
                            continue;
                        }
                    }
                    else if (line.IndexOf("\"type\":\"mouse_btn\"", StringComparison.Ordinal) >= 0)
                    {
                        if (syncPaused) continue;
                        string btnFast = "left";
                        if (line.IndexOf("\"right\"", StringComparison.Ordinal) >= 0) btnFast = "right";
                        else if (line.IndexOf("\"middle\"", StringComparison.Ordinal) >= 0) btnFast = "middle";
                        string actFast = "click";
                        if (line.IndexOf("\"down\"", StringComparison.Ordinal) >= 0) actFast = "down";
                        else if (line.IndexOf("\"up\"", StringComparison.Ordinal) >= 0) actFast = "up";
                        lock (win32InputLock)
                        {
                            if (actFast == "down" || actFast == "click")
                            {
                                UnpinViewWindow();
                                lastUserBrowseTick = Environment.TickCount;
                            }
                            Win32Input.SendMouseButton(btnFast, actFast);
                        }
                        try { streamCaptureWake.Set(); } catch { }
                        continue;
                    }

                    // Ultra-low-latency fast path for rapid media play/pause & volume (skips JSON reflection & UI TextBox redraw!)
                    if (line.IndexOf("\"type\":\"key\"") >= 0)
                    {
                        if (line.IndexOf("\"MEDIA_PLAY_PAUSE\"") >= 0)
                        {
                            lock (win32InputLock)
                            {
                                Win32Input.SendInstantPlayPause();
                            }
                            continue;
                        }
                        if (line.IndexOf("\"VOL_UP_1\"") >= 0)
                        {
                            lock (win32InputLock)
                            {
                                Win32Input.StepMasterVolumeByOne(1);
                            }
                            continue;
                        }
                        if (line.IndexOf("\"VOL_DOWN_1\"") >= 0)
                        {
                            lock (win32InputLock)
                            {
                                Win32Input.StepMasterVolumeByOne(-1);
                            }
                            continue;
                        }
                    }

                    Dictionary<string, object> obj = null;
                    try { obj = json.Deserialize<Dictionary<string, object>>(line); } catch { }
                    if (obj == null || !obj.ContainsKey("type")) continue;

                    string type = Convert.ToString(obj["type"]);
                    if (type == "hello")
                    {
                        bool isLegacyOta = obj.ContainsKey("legacy_ota") && Convert.ToBoolean(obj["legacy_ota"]);
                        if (isLegacyOta)
                        {
                            int phoneVer = obj.ContainsKey("verCode") ? Convert.ToInt32(obj["verCode"]) : 0;
                            int httpPort = obj.ContainsKey("httpPort") ? Convert.ToInt32(obj["httpPort"]) : 8765;
                            CheckAndPushLegacyPhoneUpdateAsync(session, httpPort, phoneVer, true, false, "");
                        }
                    }
                    else if (type == "legacy_ota_check")
                    {
                        int phoneVer = obj.ContainsKey("verCode") ? Convert.ToInt32(obj["verCode"]) : 0;
                        int httpPort = obj.ContainsKey("httpPort") ? Convert.ToInt32(obj["httpPort"]) : 8765;
                        bool doPush = !obj.ContainsKey("push") || Convert.ToBoolean(obj["push"]);
                        string target = obj.ContainsKey("target") ? Convert.ToString(obj["target"]) : "";
                        CheckAndPushLegacyPhoneUpdateAsync(session, httpPort, phoneVer, doPush, true, target);
                    }
                    else if (type == "ping")
                    {
                        if (!session.TrySendLine("{\"type\":\"pong\"}")) break;
                    }
                    else if (type == "paste_text")
                    {
                        if (syncPaused) continue;
                        string txt = obj.ContainsKey("text") ? Convert.ToString(obj["text"]) : "";
                        if (!string.IsNullOrEmpty(txt))
                        {
                            lock (win32InputLock)
                            {
                                EnsureLockedFocusBeforeTyping();
                                Win32Input.ApplyDiff(0, txt);
                            }
                            AppendPreview(txt);
                        }
                    }
                    else if (type == "voice_wav")
                    {
                        if (syncPaused) continue;
                        string b64 = obj.ContainsKey("b64") ? Convert.ToString(obj["b64"]) : "";
                        if (!string.IsNullOrEmpty(b64))
                        {
                            RecognizePhoneVoiceWavAsync(session, b64);
                        }
                    }
                    else if (type == "mic_stream_req")
                    {
                        bool reqActive = obj.ContainsKey("active") && Convert.ToBoolean(obj["active"]);
                        if (reqActive)
                        {
                            phoneMicManualActive = true;
                            liveMicAppName = "语音转文字";
                            UpdateLiveMicState();
                            string modeSnap = voiceHotkeyMode;
                            if (liveMicStreaming && !string.IsNullOrEmpty(modeSnap) && modeSnap != "none")
                            {
                                phoneTriggeredImeHotkey = true;
                                Thread ht = new Thread(new ThreadStart(delegate
                                {
                                    try
                                    {
                                        Thread.Sleep(180);
                                        if (!phoneMicManualActive || !liveMicStreaming) return;
                                        lock (win32InputLock)
                                        {
                                            EnsureLockedFocusBeforeTyping();
                                            Thread.Sleep(50);
                                            Win32Input.TriggerVoiceImeHotkey(modeSnap, true);
                                        }
                                        int idx = Array.IndexOf(VOICE_HOTKEY_KEYS, modeSnap);
                                        string lbl = (idx >= 0 && idx < VOICE_HOTKEY_LABELS.Length) ? VOICE_HOTKEY_LABELS[idx] : modeSnap;
                                        AppendPreview("[已自动唤起电脑语音输入 -> " + lbl + "]\r\n");
                                    }
                                    catch { }
                                }));
                                ht.IsBackground = true;
                                ht.Start();
                            }
                        }
                        else
                        {
                            bool needStopHotkey = phoneTriggeredImeHotkey;
                            phoneTriggeredImeHotkey = false;
                            phoneMicManualActive = false;
                            string modeSnap = voiceHotkeyMode;
                            if (needStopHotkey && !string.IsNullOrEmpty(modeSnap) && modeSnap != "none")
                            {
                                Thread ht = new Thread(new ThreadStart(delegate
                                {
                                    try
                                    {
                                        Thread.Sleep(180);
                                        lock (win32InputLock)
                                        {
                                            Win32Input.TriggerVoiceImeHotkey(modeSnap, false);
                                        }
                                        Thread.Sleep(100);
                                    }
                                    catch { }
                                    if (!keepMicHot) StopLiveMicStream(true);
                                }));
                                ht.IsBackground = true;
                                ht.Start();
                            }
                            else
                            {
                                if (keepMicHot)
                                {
                                    keepMicHot = false;
                                    SaveKeepMicHot(false);
                                    SafeUi(delegate { if (chkKeepMicHot != null) chkKeepMicHot.Checked = false; });
                                }
                                StopLiveMicStream(true);
                            }
                        }
                    }
                    else if (type == "diff")
                    {
                        if (syncPaused) continue;
                        int del = obj.ContainsKey("del") ? Convert.ToInt32(obj["del"]) : 0;
                        string ins = obj.ContainsKey("ins") ? Convert.ToString(obj["ins"]) : "";
                        lastTypingTick = Environment.TickCount;
                        lock (win32InputLock)
                        {
                            EnsureLockedFocusBeforeTyping();
                            Win32Input.ApplyDiff(del, ins);
                        }
                        if (!string.IsNullOrEmpty(ins))
                        {
                            AppendPreview(ins);
                        }
                    }
                    else if (type == "key")
                    {
                        if (syncPaused) continue;
                        string code = obj.ContainsKey("code") ? Convert.ToString(obj["code"]) : "";
                        string upper = code.ToUpperInvariant();
                        if (upper == "VOICE_F6_START" || upper == "VOICE_RCTRL_DOWN" || (upper == "VOICE_F6_TOGGLE" && !rctrlHeldByPhone))
                        {
                            if (!liveMicStreaming)
                            {
                                phoneMicManualActive = true;
                                liveMicAppName = "热待机·随时可说";
                                UpdateLiveMicState();
                            }
                            if (!rctrlHeldByPhone)
                            {
                                rctrlHeldByPhone = true;
                                voiceCtrlWinActive = true;
                                voiceSessionWanted = true;
                                Thread rtDown = new Thread(new ThreadStart(delegate
                                {
                                    try
                                    {
                                        lock (win32InputLock)
                                        {
                                            IntPtr curLocked;
                                            lock (lockTargetSync) { curLocked = lockedHwnd; }
                                            if (lockInputEnabled && (curLocked == IntPtr.Zero || !Win32Input.IsWindow(curLocked)))
                                            {
                                                IntPtr fgCheck = Win32Input.GetForegroundWindow();
                                                if (fgCheck != IntPtr.Zero && fgCheck != selfHwnd && (Win32Input.WindowHasCaret(fgCheck) || Win32Input.IsFocusedEditableControl()))
                                                {
                                                    UnpinViewWindow();
                                                    SetLockTarget(fgCheck);
                                                }
                                            }
                                            EnsureLockedFocusBeforeTyping();
                                            Win32Input.TriggerVoiceImeHotkey("iflytek_f6", true);
                                        }
                                        AppendPreview("[语音F6 -> 已点按 F6 开始说话]\r\n");
                                    }
                                    catch { }
                                }));
                                rtDown.IsBackground = true;
                                rtDown.Start();
                            }
                        }
                        else if (upper == "VOICE_F6_STOP" || upper == "VOICE_RCTRL_UP" || (upper == "VOICE_F6_TOGGLE" && rctrlHeldByPhone))
                        {
                            bool wasHeld = rctrlHeldByPhone;
                            rctrlHeldByPhone = false;
                            voiceCtrlWinActive = false;
                            voiceSessionWanted = false;
                            if (wasHeld)
                            {
                                Thread rtUp = new Thread(new ThreadStart(delegate
                                {
                                    try
                                    {
                                        Thread.Sleep(60);
                                        lock (win32InputLock)
                                        {
                                            Win32Input.TriggerVoiceImeHotkey("iflytek_f6", false);
                                        }
                                        VirtualMicPlayer p = activeMicPlayer;
                                        if (p != null) p.ResetWaveQueue();
                                        AppendPreview("[语音F6 -> 已点按 F6 停止说话]\r\n");
                                    }
                                    catch { }
                                }));
                                rtUp.IsBackground = true;
                                rtUp.Start();
                            }
                        }
                        else if (upper == "VOICE_CTRL_WIN_START" || upper == "VOICE_CTRL_WIN_STOP" || upper == "VOICE_CTRL_WIN")
                        {
                            string modeSnap = voiceHotkeyMode;
                            bool useDoubao = IsDoubaoMode(modeSnap);
                            bool prevActive = voiceCtrlWinActive;
                            bool isStart;
                            if (upper == "VOICE_CTRL_WIN_START")
                            {
                                isStart = true;
                                voiceSessionWanted = true;
                            }
                            else if (upper == "VOICE_CTRL_WIN_STOP")
                            {
                                isStart = false;
                                voiceSessionWanted = false;
                                lastDoubaoActiveTick = 0;
                                lock (handoffQueueLock) { pendingHandoffHwnd = IntPtr.Zero; handoffGeneration++; }
                            }
                            else
                            {
                                isStart = useDoubao ? !Win32Input.IsDoubaoVoiceVisible() : !prevActive;
                                voiceSessionWanted = isStart;
                            }
                            voiceCtrlWinActive = isStart;

                            if (isStart)
                            {
                                if (!liveMicStreaming)
                                {
                                    phoneMicManualActive = true;
                                    liveMicAppName = "热待机·随时可说";
                                    UpdateLiveMicState();
                                }
                                Thread vt = new Thread(new ThreadStart(delegate
                                {
                                    try
                                    {
                                        int secSnap = preRollSeconds;
                                        lock (win32InputLock)
                                        {
                                            IntPtr curLocked;
                                            lock (lockTargetSync) { curLocked = lockedHwnd; }
                                            if (lockInputEnabled && (curLocked == IntPtr.Zero || !Win32Input.IsWindow(curLocked)))
                                            {
                                                IntPtr fgCheck = Win32Input.GetForegroundWindow();
                                                if (fgCheck != IntPtr.Zero && fgCheck != selfHwnd && (Win32Input.WindowHasCaret(fgCheck) || Win32Input.IsFocusedEditableControl()))
                                                {
                                                    UnpinViewWindow();
                                                    SetLockTarget(fgCheck);
                                                }
                                            }
                                            EnsureLockedFocusBeforeTyping();
                                            Thread.Sleep(25);
                                            if (useDoubao)
                                            {
                                                bool directOk = Win32Input.TriggerDoubaoVoiceDirect(true);
                                                if (!directOk) Win32Input.TriggerVoiceImeHotkey(modeSnap, true);
                                            }
                                            else if (!prevActive)
                                            {
                                                Win32Input.TriggerVoiceImeHotkey(modeSnap, true);
                                            }
                                        }
                                        if (!useDoubao && !prevActive && secSnap > 0)
                                        {
                                            Thread.Sleep(220);
                                            VirtualMicPlayer p = activeMicPlayer;
                                            int preMs = (p != null) ? p.FlushPreRoll(secSnap) : 0;
                                            lastFlushedPreRollMs = preMs;
                                        }
                                        int idx = Array.IndexOf(VOICE_HOTKEY_KEYS, modeSnap);
                                        string lbl = (idx >= 0 && idx < VOICE_HOTKEY_LABELS.Length) ? VOICE_HOTKEY_LABELS[idx] : modeSnap;
                                        AppendPreview("[语音已开启 -> " + lbl + "]\r\n");
                                    }
                                    catch { }
                                }));
                                vt.IsBackground = true;
                                vt.Start();
                            }
                            else
                            {
                                Thread vt = new Thread(new ThreadStart(delegate
                                {
                                    try
                                    {
                                        lastDoubaoActiveTick = 0;
                                        if (useDoubao)
                                        {
                                            if (Win32Input.IsDoubaoVoiceVisible())
                                            {
                                                int flushed = lastFlushedPreRollMs;
                                                int waitTail = (flushed <= 0) ? 120 : Math.Min(1200, Math.Max(260, flushed));
                                                Thread.Sleep(waitTail);
                                                lock (win32InputLock)
                                                {
                                                    if (Win32Input.IsDoubaoVoiceVisible())
                                                    {
                                                        bool directOk = Win32Input.TriggerDoubaoVoiceDirect(false);
                                                        if (!directOk && Win32Input.IsDoubaoVoiceVisible())
                                                        {
                                                            Win32Input.TriggerVoiceImeHotkey(modeSnap, false);
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        else if (prevActive)
                                        {
                                            int flushed = lastFlushedPreRollMs;
                                            int waitTail = (flushed <= 0) ? 100 : Math.Min(900, Math.Max(200, flushed));
                                            Thread.Sleep(waitTail);
                                            lock (win32InputLock)
                                            {
                                                Win32Input.TriggerVoiceImeHotkey(modeSnap, false);
                                            }
                                        }
                                        Thread.Sleep(35);
                                        VirtualMicPlayer p = activeMicPlayer;
                                        if (p != null) p.ResetWaveQueue();
                                        lastFlushedPreRollMs = 0;
                                        lastDoubaoActiveTick = 0;
                                        AppendPreview("[语音已停止 · 不会误重启]\r\n");
                                    }
                                    catch { }
                                }));
                                vt.IsBackground = true;
                                vt.Start();
                            }
                        }
                        else if (upper == "SCREENSHOT_WINDOW")
                        {
                            IntPtr fg = Win32Input.GetForegroundWindow();
                            if (fg != IntPtr.Zero && fg != selfHwnd)
                            {
                                SafeUi(delegate
                                {
                                    try
                                    {
                                        using (Bitmap bmp = Win32Input.CaptureWindowBitmap(fg))
                                        {
                                            if (bmp != null) Clipboard.SetImage(bmp);
                                        }
                                    }
                                    catch { }
                                });
                            }
                        }
                        else if (upper == "SCREENSHOT_FULL")
                        {
                            SafeUi(delegate
                            {
                                try
                                {
                                    using (Bitmap bmp = Win32Input.CaptureFullScreenBitmap())
                                    {
                                        if (bmp != null) Clipboard.SetImage(bmp);
                                    }
                                }
                                catch { }
                            });
                        }
                        else
                        {
                            bool isMediaKey = upper.StartsWith("VIDEO_") || upper.StartsWith("MEDIA_") || upper.StartsWith("VOL_") || upper == "KEY_F" || upper == "SPACE" || upper == "ESC";
                            string mediaReport = "";
                            lock (win32InputLock)
                            {
                                IntPtr fgNow = Win32Input.GetForegroundWindow();
                                if (isMediaKey)
                                {
                                    if (!upper.StartsWith("VOL_") && !upper.StartsWith("MEDIA_") && (fgNow == IntPtr.Zero || fgNow == selfHwnd))
                                    {
                                        Win32Input.ActivateWindowUnderCursor(selfHwnd);
                                    }
                                }
                                else if (fgNow == IntPtr.Zero || fgNow == selfHwnd)
                                {
                                    EnsureLockedFocusBeforeTyping();
                                }
                                mediaReport = Win32Input.SendSpecialKeyWithReport(code);
                            }
                            if (isMediaKey && !string.IsNullOrEmpty(mediaReport))
                            {
                                AppendPreview("[影音] " + mediaReport + "\r\n");
                            }
                        }
                    }
                    else if (type == "pad_touch")
                    {
                        bool active = obj.ContainsKey("active") && Convert.ToBoolean(obj["active"]);
                        session.PadTouchActive = active;
                        if (active && !syncPaused)
                        {
                            lock (win32InputLock)
                            {
                                ActivateWindowUnderCursorClean();
                            }
                        }
                    }
                    else if (type == "scroll")
                    {
                        if (syncPaused) continue;
                        int dy = obj.ContainsKey("dy") ? Convert.ToInt32(obj["dy"]) : 0;
                        bool activate = obj.ContainsKey("activate") && Convert.ToBoolean(obj["activate"]);
                        lock (win32InputLock)
                        {
                            if (activate || autoFocusUnderCursor)
                            {
                                ActivateWindowUnderCursorClean();
                            }
                            Win32Input.SendMouseWheel(dy);
                        }
                    }
                    else if (type == "rtt_ping")
                    {
                        long ts = obj.ContainsKey("ts") ? Convert.ToInt64(obj["ts"]) : 0;
                        if (!session.TrySendLine("{\"type\":\"rtt_pong\",\"ts\":" + ts + "}")) break;
                    }
                    else if (type == "profile_push")
                    {
                        long ts = obj.ContainsKey("updatedAt") ? Convert.ToInt64(obj["updatedAt"]) : 0;
                        bool force = obj.ContainsKey("force") && Convert.ToBoolean(obj["force"]);
                        string rawB64 = obj.ContainsKey("raw") ? Convert.ToString(obj["raw"]) : "";
                        if (ts > 0 && !string.IsNullOrEmpty(rawB64))
                        {
                            SaveProfileSync(ts, rawB64, force);
                            // 同步推送给其他已连接的手机，保持多台设备按键配置一致
                            string relay = "{\"type\":\"profile_data\",\"updatedAt\":" + ts + ",\"raw\":\"" + rawB64 + "\"}";
                            List<PhoneSession> others = GetActiveSessionsSnapshot();
                            for (int i = 0; i < others.Count; i++)
                            {
                                if (others[i].Ip != session.Ip) others[i].TrySendLine(relay);
                            }
                        }
                    }
                    else if (type == "profile_pull")
                    {
                        long since = obj.ContainsKey("since") ? Convert.ToInt64(obj["since"]) : 0;
                        if (savedProfileUpdatedAt == 0) LoadSavedProfileSync();
                        string respRaw = "";
                        long respTs = 0;
                        lock (profileSyncLock)
                        {
                            if (savedProfileUpdatedAt > since && !string.IsNullOrEmpty(savedProfileRaw))
                            {
                                respTs = savedProfileUpdatedAt;
                                respRaw = savedProfileRaw;
                            }
                        }
                        if (respTs > 0 && !string.IsNullOrEmpty(respRaw))
                        {
                            if (!session.TrySendLine("{\"type\":\"profile_data\",\"updatedAt\":" + respTs + ",\"raw\":\"" + respRaw + "\"}")) break;
                        }
                    }
                    else if (type == "mouse_move")
                    {
                        if (syncPaused) continue;
                        string mode = obj.ContainsKey("mode") ? Convert.ToString(obj["mode"]) : "rel";
                        lock (win32InputLock)
                        {
                            if (mode == "abs")
                            {
                                double nx = obj.ContainsKey("nx") ? Convert.ToDouble(obj["nx"]) : 0.5;
                                double ny = obj.ContainsKey("ny") ? Convert.ToDouble(obj["ny"]) : 0.5;
                                MapStreamAbsToScreen(ref nx, ref ny);
                                Win32Input.SendMouseMoveAbs(nx, ny);
                            }
                            else
                            {
                                int dx = obj.ContainsKey("dx") ? Convert.ToInt32(obj["dx"]) : 0;
                                int dy = obj.ContainsKey("dy") ? Convert.ToInt32(obj["dy"]) : 0;
                                Win32Input.SendMouseMoveRel(dx, dy);
                            }
                            if (autoFocusUnderCursor)
                            {
                                lastTouchMoveTick = Environment.TickCount;
                            }
                        }
                    }
                    else if (type == "mouse_btn")
                    {
                        if (syncPaused) continue;
                        string btn = obj.ContainsKey("btn") ? Convert.ToString(obj["btn"]) : "left";
                        string action = obj.ContainsKey("action") ? Convert.ToString(obj["action"]) : "click";
                        lock (win32InputLock)
                        {
                            if (action == "down" || action == "click")
                            {
                                UnpinViewWindow();
                                lastUserBrowseTick = Environment.TickCount;
                            }
                            Win32Input.SendMouseButton(btn, action);
                        }
                    }
                    else if (type == "stream_cmd")
                    {
                        bool act = obj.ContainsKey("active") && Convert.ToBoolean(obj["active"]);
                        string md = obj.ContainsKey("mode") ? Convert.ToString(obj["mode"]) : "fast";
                        int reqFps = 30;
                        if (obj.ContainsKey("fps"))
                        {
                            try { reqFps = Convert.ToInt32(obj["fps"]); } catch { reqFps = 30; }
                        }
                        if (reqFps < 10) reqFps = 10;
                        if (reqFps > 60) reqFps = 60;
                        int reqJpegQ = 0;
                        if (obj.ContainsKey("jpeg_q"))
                        {
                            try { reqJpegQ = Convert.ToInt32(obj["jpeg_q"]); } catch { reqJpegQ = 0; }
                        }
                        if (reqJpegQ != 0)
                        {
                            if (reqJpegQ < 18) reqJpegQ = 18;
                            if (reqJpegQ > 85) reqJpegQ = 85;
                        }
                        session.StreamMode = string.IsNullOrEmpty(md) ? "fast" : md;
                        session.StreamFps = reqFps;
                        session.StreamJpegQ = reqJpegQ;
                        session.StreamActive = act;
                        if (act)
                        {
                            Interlocked.Exchange(ref forceKeyframeFlag, 1);
                            try { streamCaptureWake.Set(); } catch { }
                            EnsurePhoneStreamSender(session);
                        }
                        else
                        {
                            lock (streamRoiLock) { streamRoiActive = false; }
                            try { session.StreamSignal.Set(); } catch { }
                            try
                            {
                                TcpClient oldSc = session.StreamClient;
                                session.StreamClient = null;
                                if (oldSc != null) oldSc.Close();
                            }
                            catch { }
                        }
                    }
                    else if (type == "win_list")
                    {
                        List<KeyValuePair<long, string>> wins = Win32Input.GetVisibleWindowList(selfHwnd);
                        StringBuilder sbw = new StringBuilder();
                        sbw.Append("{\"type\":\"win_list_resp\",\"active_hwnd\":\"");
                        sbw.Append(streamFocusHwndVal.ToString());
                        sbw.Append("\",\"windows\":[");
                        for (int wi = 0; wi < wins.Count && wi < 30; wi++)
                        {
                            if (wi > 0) sbw.Append(',');
                            string safeTitle = (wins[wi].Value ?? "").Replace("\\", "\\\\").Replace("\"", "\\\"").Replace("\r", "").Replace("\n", " ");
                            if (safeTitle.Length > 48) safeTitle = safeTitle.Substring(0, 48);
                            sbw.Append("{\"hwnd\":\"");
                            sbw.Append(wins[wi].Key.ToString());
                            sbw.Append("\",\"title\":\"");
                            sbw.Append(safeTitle);
                            sbw.Append("\"}");
                        }
                        sbw.Append("]}");
                        session.TrySendLine(sbw.ToString());
                    }
                    else if (type == "stream_win")
                    {
                        string hwStr = obj.ContainsKey("hwnd") ? Convert.ToString(obj["hwnd"]) : "0";
                        long hwVal = 0L;
                        if (!string.IsNullOrEmpty(hwStr))
                        {
                            long.TryParse(hwStr, out hwVal);
                        }
                        streamFocusHwndVal = hwVal;
                        lock (streamRoiLock) { streamRoiActive = false; }
                        if (hwVal == 0L)
                        {
                            lock (streamBoundsLock) { activeStreamBounds = Rectangle.Empty; }
                        }
                        Interlocked.Exchange(ref forceKeyframeFlag, 1);
                        try { streamCaptureWake.Set(); } catch { }
                    }
                    else if (type == "stream_roi")
                    {
                        bool roiAct = obj.ContainsKey("active") && Convert.ToBoolean(obj["active"]);
                        if (roiAct)
                        {
                            double rl = 0.0, rt = 0.0, rr = 1.0, rb = 1.0;
                            try { if (obj.ContainsKey("l")) rl = Convert.ToDouble(obj["l"]); } catch { }
                            try { if (obj.ContainsKey("t")) rt = Convert.ToDouble(obj["t"]); } catch { }
                            try { if (obj.ContainsKey("r")) rr = Convert.ToDouble(obj["r"]); } catch { }
                            try { if (obj.ContainsKey("b")) rb = Convert.ToDouble(obj["b"]); } catch { }
                            if (rl < 0.0) rl = 0.0; if (rt < 0.0) rt = 0.0;
                            if (rr > 1.0) rr = 1.0; if (rb > 1.0) rb = 1.0;
                            if (rr - rl >= 0.05 && rb - rt >= 0.05 && (rr - rl < 0.98 || rb - rt < 0.98))
                            {
                                lock (streamRoiLock)
                                {
                                    streamRoiActive = true;
                                    streamRoiL = rl; streamRoiT = rt; streamRoiR = rr; streamRoiB = rb;
                                }
                            }
                            else
                            {
                                lock (streamRoiLock) { streamRoiActive = false; }
                            }
                        }
                        else
                        {
                            lock (streamRoiLock) { streamRoiActive = false; }
                        }
                        Interlocked.Exchange(ref forceKeyframeFlag, 1);
                        try { streamCaptureWake.Set(); } catch { }
                    }
                    else if (type == "sys_cmd")
                    {
                        string cmd = obj.ContainsKey("cmd") ? Convert.ToString(obj["cmd"]).ToUpperInvariant() : "";
                        if (cmd == "SHOW_DESKTOP") { lock (win32InputLock) { Win32Input.SendSpecialKey("SHOW_DESKTOP"); } }
                        else if (cmd == "LOCK_PC") { try { Win32Input.LockWorkStation(); } catch { } }
                        else if (cmd == "REBOOT_PC") { try { Process.Start("shutdown", "/r /t 3"); } catch { } }
                        else if (cmd == "SHUTDOWN_PC") { try { Process.Start("shutdown", "/s /t 3"); } catch { } }
                        else if (cmd == "SCREENSHOT_FULL")
                        {
                            SafeUi(delegate
                            {
                                try
                                {
                                    using (Bitmap bmp = Win32Input.CaptureFullScreenBitmap())
                                    {
                                        if (bmp != null) Clipboard.SetImage(bmp);
                                    }
                                }
                                catch { }
                            });
                        }
                    }
                    else if (type == "lock_cmd")
                    {
                        string action = obj.ContainsKey("action") ? Convert.ToString(obj["action"]) : "";
                        if (action == "toggle")
                        {
                            lockInputEnabled = !lockInputEnabled;
                            SafeUi(delegate { chkLockInput.Checked = lockInputEnabled; });
                            if (!lockInputEnabled) ClearLockTarget();
                            else UpdateLockUiAndNotify();
                        }
                        else if (action == "clear")
                        {
                            ClearLockTarget();
                        }
                    }
                }
            }
            catch { }
            finally
            {
                lock (sessionsLock)
                {
                    connectingIps.Remove(ip);
                    PhoneSession cur;
                    if (session != null && phoneSessions.TryGetValue(ip, out cur) && cur == session)
                    {
                        phoneSessions.Remove(ip);
                    }
                }
                if (session != null)
                {
                    session.CloseAll();
                }
                else if (client != null)
                {
                    try { client.Close(); } catch { }
                }
                if (appRunning)
                {
                    UpdateConnectedStatusUi();
                }
            }
        }

        private void EnsurePhoneStreamSender(PhoneSession session)
        {
            if (session == null || !session.Alive || session.StreamSenderRunning) return;
            lock (session.StreamFrameLock)
            {
                if (session.StreamSenderRunning) return;
                session.StreamSenderRunning = true;
            }
            Thread t = new Thread(new ThreadStart(delegate { PhoneStreamSenderWorker(session); }));
            t.IsBackground = true;
            t.Start();
        }

        // 每台开启向日葵控屏的手机拥有独立 TCP 8100 发送线程：慢手机绝不拖慢快手机！
        private void PhoneStreamSenderWorker(PhoneSession session)
        {
            byte[] hdr = new byte[12];
            byte[] packetBuf = null;
            try
            {
                while (true)
                {
                    lock (session.StreamFrameLock)
                    {
                        if (!appRunning || !session.Alive || !session.StreamActive)
                        {
                            session.StreamSenderRunning = false;
                            return;
                        }
                    }
                    TcpClient sc = null;
                    try
                    {
                        sc = CreateDirectBypassVpnTcpClient(session.Ip);
                        sc.NoDelay = true;
                        sc.SendBufferSize = 131072;
                        sc.ReceiveBufferSize = 4096;
                        sc.SendTimeout = 3000;
                        sc.ReceiveTimeout = 2500;
                        IAsyncResult ar = sc.BeginConnect(session.Ip, STREAM_TCP_PORT, null, null);
                        if (!ar.AsyncWaitHandle.WaitOne(2000, false))
                        {
                            try { sc.Close(); } catch { }
                            Thread.Sleep(350);
                            continue;
                        }
                        sc.EndConnect(ar);
                        session.StreamClient = sc;
                        NetworkStream ns = sc.GetStream();

                        long lastSentSeq = 0;
                        int inFlight = 0;

                        while (appRunning && session.Alive && session.StreamActive && sc.Connected)
                        {
                            byte[] sendData = null;
                            int sLen = 0; int sW = 0; int sH = 0; int sEx = 0; int sEy = 0;
                            lock (session.StreamFrameLock)
                            {
                                if (session.PendingFrame != null && session.PendingSeq > lastSentSeq)
                                {
                                    sendData = session.PendingFrame;
                                    sLen = session.PendingLen;
                                    sW = session.PendingW;
                                    sH = session.PendingH;
                                    sEx = session.PendingEncX;
                                    sEy = session.PendingEncY;
                                    lastSentSeq = session.PendingSeq;
                                    session.PendingFrame = null;
                                }
                            }
                            if (sendData == null)
                            {
                                session.StreamSignal.WaitOne(25);
                                continue;
                            }
                            while (ns.DataAvailable && inFlight > 0)
                            {
                                int ack = ns.ReadByte();
                                if (ack < 0) throw new IOException("Stream closed");
                                inFlight--;
                            }
                            if (inFlight >= 1)
                            {
                                int ack = ns.ReadByte();
                                if (ack < 0) throw new IOException("Stream closed");
                                inFlight--;
                            }
                            int totalLen = 12 + sLen;
                            if (packetBuf == null || packetBuf.Length < totalLen)
                            {
                                packetBuf = new byte[Math.Max(totalLen, 65536)];
                            }
                            WriteBeInt(packetBuf, 0, sLen);
                            WriteBeUShort(packetBuf, 4, sW);
                            WriteBeUShort(packetBuf, 6, sH);
                            WriteBeUShort(packetBuf, 8, sEx);
                            WriteBeUShort(packetBuf, 10, sEy);
                            Buffer.BlockCopy(sendData, 0, packetBuf, 12, sLen);
                            ns.Write(packetBuf, 0, totalLen);
                            inFlight++;
                        }
                    }
                    catch
                    {
                        if (appRunning && session.Alive && session.StreamActive)
                        {
                            Thread.Sleep(150);
                        }
                    }
                    finally
                    {
                        if (session.StreamClient == sc) session.StreamClient = null;
                        if (sc != null) { try { sc.Close(); } catch { } }
                    }
                }
            }
            finally
            {
                lock (session.StreamFrameLock)
                {
                    session.StreamSenderRunning = false;
                }
            }
        }

        private static bool IsSameLanSubnet(string remoteIp, List<string> localIps)
        {
            if (string.IsNullOrEmpty(remoteIp) || localIps == null) return false;
            int lastDot = remoteIp.LastIndexOf('.');
            if (lastDot <= 0) return false;
            string prefix = remoteIp.Substring(0, lastDot + 1);
            for (int i = 0; i < localIps.Count; i++)
            {
                if (localIps[i] != null && localIps[i].StartsWith(prefix)) return true;
            }
            return false;
        }

        private static long ComputeFastBitmapHash(Bitmap bmp)
        {
            Rectangle rect = new Rectangle(0, 0, bmp.Width, bmp.Height);
            BitmapData bd = bmp.LockBits(rect, ImageLockMode.ReadOnly, PixelFormat.Format32bppRgb);
            try
            {
                long h = 1469598103934665603L;
                int stride = bd.Stride;
                int stepY = Math.Max(8, bmp.Height / 32);
                int stepX = Math.Max(8, bmp.Width / 40);
                for (int y = 0; y < bmp.Height; y += stepY)
                {
                    int rowOff = y * stride;
                    for (int x = 0; x < bmp.Width; x += stepX)
                    {
                        int px = Marshal.ReadInt32(bd.Scan0, rowOff + (x << 2));
                        h = (h ^ (uint)px) * 1099511628211L;
                    }
                }
                return h;
            }
            finally
            {
                bmp.UnlockBits(bd);
            }
        }

        private List<PhoneSession> GetActiveStreamingSessions(out string bestMode, out int bestFps, out bool anySameLan, out int bestJpegQ)
        {
            List<PhoneSession> streaming = new List<PhoneSession>();
            bestMode = "720p";
            bestFps = 30;
            anySameLan = false;
            bestJpegQ = 0;
            int bestRank = -1;
            int maxFps = 0;
            int minExplicitQ = 0;
            List<string> localIps = new List<string>(GetLocalLanIps());
            List<PhoneSession> all = GetActiveSessionsSnapshot();
            for (int i = 0; i < all.Count; i++)
            {
                PhoneSession s = all[i];
                if (!s.Alive || !s.StreamActive) continue;
                streaming.Add(s);
                if (IsSameLanSubnet(s.Ip, localIps)) anySameLan = true;
                string md = s.StreamMode ?? "720p";
                int rank = 1;
                if (md == "1080p") rank = 5;
                else if (md == "720p" || md == "balanced" || md == "game") rank = 4;
                else if (md == "480p") rank = 3;
                else if (md == "360p" || md == "fast") rank = 2;
                else if (md == "240p") rank = 1;
                if (rank > bestRank)
                {
                    bestRank = rank;
                    bestMode = md;
                }
                int sf = s.StreamFps;
                if (sf < 10) sf = 30;
                if (sf > maxFps) maxFps = sf;
                int jq = s.StreamJpegQ;
                if (jq >= 18 && jq <= 85)
                {
                    if (minExplicitQ == 0 || jq < minExplicitQ) minExplicitQ = jq;
                }
            }
            if (maxFps > 0) bestFps = maxFps;
            bestJpegQ = minExplicitQ;
            return streaming;
        }

        private static ImageCodecInfo GetJpegEncoder()
        {
            ImageCodecInfo[] codecs = ImageCodecInfo.GetImageEncoders();
            for (int i = 0; i < codecs.Length; i++)
            {
                if (codecs[i].FormatID == ImageFormat.Jpeg.Guid) return codecs[i];
            }
            return null;
        }

        private static void WriteBeInt(byte[] buf, int off, int v)
        {
            buf[off] = (byte)((v >> 24) & 0xFF);
            buf[off + 1] = (byte)((v >> 16) & 0xFF);
            buf[off + 2] = (byte)((v >> 8) & 0xFF);
            buf[off + 3] = (byte)(v & 0xFF);
        }

        private static void WriteBeUShort(byte[] buf, int off, int v)
        {
            buf[off] = (byte)((v >> 8) & 0xFF);
            buf[off + 1] = (byte)(v & 0xFF);
        }

        // 一次 4 核并行抓屏编码，广播分发给全部开启控屏的手机（多台同看 60 帧零额外编码开销！）
        private void ScreenStreamWorker()
        {
            const uint SRCCOPY = 0x00CC0020;
            ImageCodecInfo jpegCodec = GetJpegEncoder();
            if (jpegCodec == null) return;
            while (appRunning)
            {
                string initialMode;
                int initialFps;
                bool initialLan;
                int initialQ;
                List<PhoneSession> initialTargets = GetActiveStreamingSessions(out initialMode, out initialFps, out initialLan, out initialQ);
                if (initialTargets.Count == 0)
                {
                    Thread.Sleep(120);
                    continue;
                }

                Bitmap srcBmp = null;
                Graphics gSrc = null;
                bool timerBoosted = false;
                const int SLOT_COUNT = 4;
                Bitmap[] slotBmps = new Bitmap[SLOT_COUNT];
                Graphics[] slotGs = new Graphics[SLOT_COUNT];
                MemoryStream[] slotMs = new MemoryStream[SLOT_COUNT];
                EncoderParameters[] slotEps = new EncoderParameters[SLOT_COUNT];
                long[] slotQuals = new long[SLOT_COUNT];
                int[] slotWs = new int[SLOT_COUNT];
                int[] slotHs = new int[SLOT_COUNT];
                int[] slotBusy = new int[SLOT_COUNT];

                try
                {
                    Win32Input.timeBeginPeriod(1);
                    timerBoosted = true;

                    for (int i = 0; i < SLOT_COUNT; i++)
                    {
                        slotMs[i] = new MemoryStream(65536);
                        slotEps[i] = new EncoderParameters(1);
                        slotQuals[i] = -1L;
                    }

                    int curSrcW = 0;
                    int curSrcH = 0;
                    int nextSlot = 0;
                    long seqCounter = 0;
                    Stopwatch sw = new Stopwatch();
                    Stopwatch idleSw = Stopwatch.StartNew();
                    long lastFrameHash = 0;
                    int lastSentCurX = -1;
                    int lastSentCurY = -1;
                    int lastSentCurShape = -1;
                    int lastSentW = 0;
                    int lastSentH = 0;
                    long lastSentMs = 0;
                    int motionStreak = 0;

                    while (appRunning)
                    {
                        string mode;
                        int reqFps;
                        bool sameLan;
                        int reqJpegQ;
                        List<PhoneSession> targets = GetActiveStreamingSessions(out mode, out reqFps, out sameLan, out reqJpegQ);
                        if (targets.Count == 0) break;

                        for (int tIdx = 0; tIdx < targets.Count; tIdx++)
                        {
                            if (!targets[tIdx].StreamSenderRunning)
                            {
                                EnsurePhoneStreamSender(targets[tIdx]);
                            }
                        }

                        sw.Reset();
                        sw.Start();

                        int curX; int curY;
                        Win32Input.GetNormalizedCursor(out curX, out curY);
                        int curShape = Win32Input.GetCursorShapeCode() & 0x0F;
                        // 同一局域网 Wi-Fi 下按用户所选分辨率与帧率（20/30/40/50帧）高速直连；外网自动降帧省流
                        int effectiveFps = sameLan ? reqFps : Math.Min(reqFps, 20);
                        if (effectiveFps < 10) effectiveFps = 20;
                        if (effectiveFps > 60) effectiveFps = 60;

                        int maxW = 1280;
                        long quality = sameLan ? 68L : 54L;
                        if (mode == "1080p")
                        {
                            maxW = 1920;
                            quality = sameLan ? 72L : 56L;
                        }
                        else if (mode == "720p" || mode == "balanced" || mode == "game")
                        {
                            maxW = 1280;
                            quality = sameLan ? 68L : 54L;
                        }
                        else if (mode == "480p")
                        {
                            maxW = 854;
                            quality = sameLan ? 66L : 52L;
                        }
                        else if (mode == "360p" || mode == "fast")
                        {
                            maxW = 640;
                            quality = sameLan ? 60L : 48L;
                        }
                        else if (mode == "240p")
                        {
                            maxW = 480;
                            quality = 46L;
                        }
                        if (reqJpegQ >= 18 && reqJpegQ <= 85)
                        {
                            quality = reqJpegQ;
                        }

                        Rectangle screenBounds = Screen.PrimaryScreen.Bounds;
                        Rectangle bounds = screenBounds;
                        long focusHw = streamFocusHwndVal;
                        if (focusHw != 0L)
                        {
                            Rectangle winRc;
                            if (Win32Input.TryGetWindowRectClamped(new IntPtr(focusHw), screenBounds, out winRc))
                            {
                                bounds = winRc;
                                // 将全局光标归一化坐标映射到当前监控窗口内部
                                int absPx = screenBounds.Left + (int)((long)curX * screenBounds.Width / 10000L);
                                int absPy = screenBounds.Top + (int)((long)curY * screenBounds.Height / 10000L);
                                curX = Math.Max(0, Math.Min(10000, (int)((long)(absPx - bounds.Left) * 10000L / Math.Max(1, bounds.Width))));
                                curY = Math.Max(0, Math.Min(10000, (int)((long)(absPy - bounds.Top) * 10000L / Math.Max(1, bounds.Height))));
                            }
                            else
                            {
                                streamFocusHwndVal = 0L;
                            }
                        }
                        lock (streamBoundsLock) { activeStreamBounds = (focusHw != 0L && streamFocusHwndVal != 0L) ? bounds : Rectangle.Empty; }
                        bool isRoiCropped = false;
                        if (targets.Count == 1)
                        {
                            bool rAct; double rl, rt, rr, rb;
                            lock (streamRoiLock) { rAct = streamRoiActive; rl = streamRoiL; rt = streamRoiT; rr = streamRoiR; rb = streamRoiB; }
                            if (rAct)
                            {
                                int rx = bounds.Left + (int)Math.Round(rl * bounds.Width);
                                int ry = bounds.Top + (int)Math.Round(rt * bounds.Height);
                                int rw = Math.Max(64, (int)Math.Round((rr - rl) * bounds.Width));
                                int rh = Math.Max(64, (int)Math.Round((rb - rt) * bounds.Height));
                                if (rx + rw > bounds.Right) rw = Math.Max(64, bounds.Right - rx);
                                if (ry + rh > bounds.Bottom) rh = Math.Max(64, bounds.Bottom - ry);
                                if (rw >= 64 && rh >= 64)
                                {
                                    bounds = new Rectangle(rx, ry, rw, rh);
                                    isRoiCropped = true;
                                }
                            }
                        }
                        int outW = bounds.Width > maxW ? maxW : bounds.Width;
                        int outH = (int)((long)bounds.Height * outW / Math.Max(1, bounds.Width));
                        if (!isRoiCropped)
                        {
                            if (outW < 320) outW = 320;
                            if (outH < 180) outH = 180;
                        }
                        else
                        {
                            if (outW < 64) outW = 64;
                            if (outH < 64) outH = 64;
                        }
                        outW = outW & ~1;
                        outH = outH & ~1;

                        int slotIdx = -1;
                        for (int k = 0; k < SLOT_COUNT; k++)
                        {
                            int cand = (nextSlot + k) % SLOT_COUNT;
                            if (Interlocked.CompareExchange(ref slotBusy[cand], 1, 0) == 0)
                            {
                                slotIdx = cand;
                                nextSlot = (cand + 1) % SLOT_COUNT;
                                break;
                            }
                        }
                        if (slotIdx < 0)
                        {
                            Thread.Sleep(2);
                            continue;
                        }

                        try
                        {
                            if (slotBmps[slotIdx] == null || slotWs[slotIdx] != outW || slotHs[slotIdx] != outH)
                            {
                                if (slotGs[slotIdx] != null) { slotGs[slotIdx].Dispose(); slotGs[slotIdx] = null; }
                                if (slotBmps[slotIdx] != null) { slotBmps[slotIdx].Dispose(); slotBmps[slotIdx] = null; }
                                slotBmps[slotIdx] = new Bitmap(outW, outH, PixelFormat.Format32bppRgb);
                                slotGs[slotIdx] = Graphics.FromImage(slotBmps[slotIdx]);
                                slotWs[slotIdx] = outW;
                                slotHs[slotIdx] = outH;
                            }
                            bool needScale = (outW != bounds.Width || outH != bounds.Height);
                            if (needScale && (srcBmp == null || curSrcW != bounds.Width || curSrcH != bounds.Height))
                            {
                                if (gSrc != null) { gSrc.Dispose(); gSrc = null; }
                                if (srcBmp != null) { srcBmp.Dispose(); srcBmp = null; }
                                srcBmp = new Bitmap(bounds.Width, bounds.Height, PixelFormat.Format32bppRgb);
                                gSrc = Graphics.FromImage(srcBmp);
                                curSrcW = bounds.Width;
                                curSrcH = bounds.Height;
                            }

                            IntPtr hdcScreen = Win32Input.GetDC(IntPtr.Zero);
                            IntPtr hdcDst = IntPtr.Zero;
                            IntPtr hdcRam = IntPtr.Zero;
                            try
                            {
                                if (!needScale)
                                {
                                    hdcDst = slotGs[slotIdx].GetHdc();
                                    Win32Input.BitBlt(hdcDst, 0, 0, outW, outH, hdcScreen, bounds.Left, bounds.Top, SRCCOPY);
                                }
                                else
                                {
                                    hdcRam = gSrc.GetHdc();
                                    Win32Input.BitBlt(hdcRam, 0, 0, bounds.Width, bounds.Height, hdcScreen, bounds.Left, bounds.Top, SRCCOPY);
                                    hdcDst = slotGs[slotIdx].GetHdc();
                                    Win32Input.SetStretchBltMode(hdcDst, 3);
                                    Win32Input.StretchBlt(hdcDst, 0, 0, outW, outH, hdcRam, 0, 0, bounds.Width, bounds.Height, SRCCOPY);
                                }
                            }
                            finally
                            {
                                if (hdcDst != IntPtr.Zero) slotGs[slotIdx].ReleaseHdc(hdcDst);
                                if (hdcRam != IntPtr.Zero) gSrc.ReleaseHdc(hdcRam);
                                if (hdcScreen != IntPtr.Zero) Win32Input.ReleaseDC(IntPtr.Zero, hdcScreen);
                            }

                            long nowIdleMs = idleSw.ElapsedMilliseconds;
                            long frameHash = ComputeFastBitmapHash(slotBmps[slotIdx]);
                            bool forceKf = (Interlocked.Exchange(ref forceKeyframeFlag, 0) != 0);
                            bool unchanged = (!forceKf
                                && frameHash == lastFrameHash
                                && outW == lastSentW && outH == lastSentH
                                && curX == lastSentCurX && curY == lastSentCurY && curShape == lastSentCurShape
                                && (nowIdleMs - lastSentMs) < 900);
                            if (unchanged)
                            {
                                motionStreak = 0;
                                Interlocked.Exchange(ref slotBusy[slotIdx], 0);
                                int targetWait = Math.Max(16, 1000 / effectiveFps);
                                int elIdle = (int)sw.ElapsedMilliseconds;
                                if (elIdle < targetWait) streamCaptureWake.WaitOne(targetWait - elIdle);
                                continue;
                            }
                            if (frameHash != lastFrameHash)
                            {
                                motionStreak = Math.Min(10, motionStreak + 1);
                            }
                            else
                            {
                                motionStreak = 0;
                            }
                            if (motionStreak >= 2)
                            {
                                quality = (reqJpegQ >= 18 && reqJpegQ <= 85)
                                    ? Math.Max(18L, quality - 10L)
                                    : Math.Max(30L, quality - 16L);
                            }
                            lastFrameHash = frameHash;
                            lastSentW = outW;
                            lastSentH = outH;
                            lastSentCurX = curX;
                            lastSentCurY = curY;
                            lastSentCurShape = curShape;
                            lastSentMs = nowIdleMs;

                            int capIdx = slotIdx;
                            int capW = isRoiCropped ? (outW | 0x8000) : outW;
                            int capH = outH;
                            long capQual = quality;
                            long capSeq = ++seqCounter;
                            int capEncX = (curX & 0x3FFF) | ((curShape & 0x03) << 14);
                            int capEncY = (curY & 0x3FFF) | (((curShape >> 2) & 0x03) << 14);

                            ThreadPool.QueueUserWorkItem(delegate
                            {
                                try
                                {
                                    if (slotQuals[capIdx] != capQual)
                                    {
                                        if (slotEps[capIdx].Param[0] != null) slotEps[capIdx].Param[0].Dispose();
                                        slotEps[capIdx].Param[0] = new EncoderParameter(System.Drawing.Imaging.Encoder.Quality, capQual);
                                        slotQuals[capIdx] = capQual;
                                    }
                                    MemoryStream lms = slotMs[capIdx];
                                    lms.SetLength(0);
                                    lms.Position = 0;
                                    slotBmps[capIdx].Save(lms, jpegCodec, slotEps[capIdx]);
                                    int jLen = (int)lms.Length;
                                    byte[] copy = new byte[jLen];
                                    Buffer.BlockCopy(lms.GetBuffer(), 0, copy, 0, jLen);

                                    string unusedMode;
                                    int unusedFps;
                                    bool unusedLan;
                                    int unusedQ;
                                    List<PhoneSession> fanout = GetActiveStreamingSessions(out unusedMode, out unusedFps, out unusedLan, out unusedQ);
                                    for (int f = 0; f < fanout.Count; f++)
                                    {
                                        fanout[f].PushStreamFrame(copy, jLen, capW, capH, capEncX, capEncY, capSeq);
                                    }
                                }
                                catch { }
                                finally
                                {
                                    Interlocked.Exchange(ref slotBusy[capIdx], 0);
                                }
                            });
                        }
                        catch
                        {
                            Interlocked.Exchange(ref slotBusy[slotIdx], 0);
                        }

                        int targetInterval = Math.Max(16, 1000 / effectiveFps);
                        int elapsed = (int)sw.ElapsedMilliseconds;
                        if (elapsed < targetInterval) streamCaptureWake.WaitOne(targetInterval - elapsed);
                    }
                }
                catch { Thread.Sleep(300); }
                finally
                {
                    for (int w = 0; w < 25; w++)
                    {
                        bool anyBusy = false;
                        for (int i = 0; i < SLOT_COUNT; i++) { if (Interlocked.CompareExchange(ref slotBusy[i], 0, 0) != 0) anyBusy = true; }
                        if (!anyBusy) break;
                        Thread.Sleep(10);
                    }
                    if (timerBoosted) { try { Win32Input.timeEndPeriod(1); } catch { } }
                    for (int i = 0; i < SLOT_COUNT; i++)
                    {
                        if (slotEps[i] != null) { try { slotEps[i].Dispose(); } catch { } }
                        if (slotMs[i] != null) { try { slotMs[i].Dispose(); } catch { } }
                        if (slotGs[i] != null) { try { slotGs[i].Dispose(); } catch { } }
                        if (slotBmps[i] != null) { try { slotBmps[i].Dispose(); } catch { } }
                    }
                    if (gSrc != null) { try { gSrc.Dispose(); } catch { } }
                    if (srcBmp != null) { try { srcBmp.Dispose(); } catch { } }
                }
            }
        }

        private void AppendPreview(string text)
        {
            SafeUi(delegate
            {
                if (txtPreview.Text.StartsWith("提示："))
                {
                    txtPreview.Text = "";
                }
                string next = txtPreview.Text + text;
                if (next.Length > 400)
                {
                    next = next.Substring(next.Length - 400);
                }
                txtPreview.Text = next;
                txtPreview.SelectionStart = txtPreview.Text.Length;
                txtPreview.ScrollToCaret();
            });
        }

        private void UpdateStatus(string text, Color color)
        {
            SafeUi(delegate
            {
                lblStatus.Text = text;
                lblStatus.ForeColor = color;
            });
        }

        private void SafeUi(Action act)
        {
            try
            {
                if (this.IsHandleCreated && !this.IsDisposed)
                {
                    this.BeginInvoke(act);
                }
            }
            catch { }
        }

        private int lastSkippedUpdateCode = 0;

        private static string ComputeFileSha256(string path)
        {
            try
            {
                using (System.Security.Cryptography.SHA256 sha = System.Security.Cryptography.SHA256.Create())
                using (FileStream fs = File.OpenRead(path))
                {
                    byte[] hash = sha.ComputeHash(fs);
                    StringBuilder sb = new StringBuilder(hash.Length * 2);
                    for (int i = 0; i < hash.Length; i++) sb.Append(hash[i].ToString("x2"));
                    return sb.ToString();
                }
            }
            catch { return ""; }
        }

        private void CheckUpdateAsync(bool manual)
        {
            Thread t = new Thread(new ThreadStart(delegate
            {
                try
                {
                    ServicePointManager.SecurityProtocol = (SecurityProtocolType)3072 | SecurityProtocolType.Tls;
                    string cb = "?t=" + DateTime.UtcNow.Ticks;
                    string body = DownloadStringWithFallback(VERSION_JSON_MIRROR + cb, VERSION_JSON_DIRECT + cb);
                    if (string.IsNullOrEmpty(body))
                    {
                        if (manual) SafeUi(delegate { MessageBox.Show("暂时无法连接到更新服务器，请稍后重试。", "检查更新"); });
                        return;
                    }
                    JavaScriptSerializer json = new JavaScriptSerializer();
                    Dictionary<string, object> obj = json.Deserialize<Dictionary<string, object>>(body);
                    if (obj == null || !obj.ContainsKey("pcInputVersionCode"))
                    {
                        if (manual) SafeUi(delegate { MessageBox.Show("当前已是最新版本 v" + CURRENT_VERSION_NAME, "检查更新"); });
                        return;
                    }
                    int remoteCode = Convert.ToInt32(obj["pcInputVersionCode"]);
                    string remoteName = obj.ContainsKey("pcInputVersionName") ? Convert.ToString(obj["pcInputVersionName"]) : "新版本";
                    string exeUrl = obj.ContainsKey("pcInputExeUrl") ? Convert.ToString(obj["pcInputExeUrl"]) : "";

                    if (remoteCode > CURRENT_VERSION_CODE && !string.IsNullOrEmpty(exeUrl))
                    {
                        if (!manual && remoteCode == lastSkippedUpdateCode) return;
                        UpdateStatus("发现电脑端新版本 v" + remoteName + "，正在下载更新...", Color.FromArgb(56, 189, 248));
                        string curExe = Application.ExecutablePath;
                        string newExe = curExe + ".new";
                        string exeBust = exeUrl + (exeUrl.IndexOf('?') >= 0 ? "&" : "?") + "v=" + remoteCode + "&t=" + DateTime.UtcNow.Ticks;
                        string mirrorExe = "https://gh-proxy.com/" + exeBust;
                        string mirrorExe2 = "https://ghfast.top/" + exeBust;
                        bool dlOk = DownloadFileWithFallback(mirrorExe, mirrorExe2, newExe);
                        if (!dlOk) dlOk = DownloadFileWithFallback(exeBust, exeUrl, newExe);
                        if (dlOk && File.Exists(newExe))
                        {
                            FileInfo fi = new FileInfo(newExe);
                            string curHash = ComputeFileSha256(curExe);
                            string newHash = ComputeFileSha256(newExe);
                            if (fi.Length < 20000 || (!string.IsNullOrEmpty(curHash) && string.Equals(curHash, newHash, StringComparison.OrdinalIgnoreCase)))
                            {
                                try { File.Delete(newExe); } catch { }
                                lastSkippedUpdateCode = remoteCode;
                                UpdateStatus("云端安装包与当前版本一致，已自动防死循环跳过", Color.FromArgb(250, 204, 21));
                                if (manual) SafeUi(delegate { MessageBox.Show("检测到云端安装包尚未同步或与当前文件完全相同，已跳过覆盖以防循环更新。", "检查更新"); });
                                return;
                            }
                            string batPath = Path.Combine(Path.GetTempPath(), "pockethub_self_update.cmd");
                            string bat = "@echo off\r\n" +
                                         "for /L %%i in (1,1,12) do (\r\n" +
                                         "  ping -n 2 127.0.0.1 >nul\r\n" +
                                         "  move /y \"" + newExe + "\" \"" + curExe + "\" >nul 2>&1\r\n" +
                                         "  if not exist \"" + newExe + "\" goto launch\r\n" +
                                         ")\r\n" +
                                         ":launch\r\n" +
                                         "start \"\" \"" + curExe + "\"\r\n" +
                                         "del \"%~f0\"\r\n";
                            File.WriteAllText(batPath, bat, Encoding.Default);
                            ProcessStartInfo psi = new ProcessStartInfo("cmd.exe", "/c \"" + batPath + "\"");
                            psi.WindowStyle = ProcessWindowStyle.Hidden;
                            psi.CreateNoWindow = true;
                            Process.Start(psi);
                            SafeUi(delegate { ExitApp(); });
                        }
                    }
                    else if (manual)
                    {
                        SafeUi(delegate { MessageBox.Show("当前已是最新版本 v" + CURRENT_VERSION_NAME, "检查更新"); });
                    }
                }
                catch
                {
                    if (manual) SafeUi(delegate { MessageBox.Show("检查更新失败，请检查网络连接。", "检查更新"); });
                }
            }));
            t.IsBackground = true;
            t.Start();
        }


        private static bool DetectPcAppUsingMicrophone(out string appName)
        {
            appName = "";
            try
            {
                using (RegistryKey root = Registry.CurrentUser.OpenSubKey(@"SOFTWARE\Microsoft\Windows\CurrentVersion\CapabilityAccessManager\ConsentStore\microphone"))
                {
                    if (root == null) return false;
                    if (ScanMicConsentKey(root, out appName)) return true;
                    using (RegistryKey nonPkg = root.OpenSubKey("NonPackaged"))
                    {
                        if (nonPkg != null && ScanMicConsentKey(nonPkg, out appName)) return true;
                    }
                }
            }
            catch { }
            return false;
        }

        private static bool ScanMicConsentKey(RegistryKey parent, out string appName)
        {
            appName = "";
            try
            {
                string[] names = parent.GetSubKeyNames();
                for (int i = 0; i < names.Length; i++)
                {
                    string subName = names[i];
                    if (string.Equals(subName, "NonPackaged", StringComparison.OrdinalIgnoreCase)) continue;
                    using (RegistryKey sub = parent.OpenSubKey(subName))
                    {
                        if (sub == null) continue;
                        object startObj = sub.GetValue("LastUsedTimeStart");
                        object stopObj = sub.GetValue("LastUsedTimeStop");
                        if (startObj != null && stopObj != null)
                        {
                            long startVal = Convert.ToInt64(startObj);
                            long stopVal = Convert.ToInt64(stopObj);
                            if (startVal > 0 && stopVal == 0)
                            {
                                appName = ExtractFriendlyMicAppName(subName);
                                return true;
                            }
                        }
                    }
                }
            }
            catch { }
            return false;
        }

        private static string ExtractFriendlyMicAppName(string regSubKeyName)
        {
            if (string.IsNullOrEmpty(regSubKeyName)) return "语音转文字";
            try
            {
                string s = regSubKeyName.Replace('#', '/');
                int slash = s.LastIndexOf('/');
                if (slash >= 0 && slash + 1 < s.Length) s = s.Substring(slash + 1);
                if (s.EndsWith(".exe", StringComparison.OrdinalIgnoreCase)) s = s.Substring(0, s.Length - 4);
                int under = s.IndexOf('_');
                if (under > 0) s = s.Substring(0, under);
                if (s.Equals("chrome", StringComparison.OrdinalIgnoreCase)) return "Chrome 语音转文字";
                if (s.Equals("msedge", StringComparison.OrdinalIgnoreCase)) return "Edge 语音转文字";
                if (s.Equals("wechat", StringComparison.OrdinalIgnoreCase)) return "微信语音";
                if (s.Equals("qq", StringComparison.OrdinalIgnoreCase)) return "QQ语音";
                if (s.Length > 14) s = s.Substring(0, 14);
                return s;
            }
            catch { return "语音转文字"; }
        }

        private void CloseActiveMicTcp()
        {
            TcpClient c;
            lock (micTcpLock)
            {
                c = activeMicTcp;
                activeMicTcp = null;
            }
            if (c != null)
            {
                try { c.Close(); } catch { }
            }
        }

        private void RefreshVirtualMicButtonUi()
        {
            SafeUi(delegate
            {
                if (btnVirtualMic == null || btnVirtualMic.IsDisposed) return;
                if (installingVbCable)
                {
                    btnVirtualMic.Text = "正在下载并启动 VB-Cable 虚拟声卡安装...";
                    btnVirtualMic.BackColor = Color.FromArgb(180, 83, 9);
                    return;
                }
                string cname;
                int devId = VirtualMicPlayer.FindVirtualCableDeviceId(out cname);
                if (devId < 0)
                {
                    btnVirtualMic.Text = "一键安装虚拟声卡（让手机变电脑麦克风）";
                    btnVirtualMic.BackColor = Color.FromArgb(217, 119, 6);
                }
                else if (liveMicStreaming)
                {
                    btnVirtualMic.Text = "● 手机语音转文字收音中（降噪+AGC · 点此停止）";
                    btnVirtualMic.BackColor = Color.FromArgb(220, 38, 38);
                }
                else
                {
                    btnVirtualMic.Text = "虚拟声卡已就绪（点此弹起手机语音收音）";
                    btnVirtualMic.BackColor = Color.FromArgb(14, 116, 144);
                }
            });
        }

        private void OnVirtualMicButtonClick()
        {
            if (installingVbCable) return;
            string cname;
            int devId = VirtualMicPlayer.FindVirtualCableDeviceId(out cname);
            if (devId < 0)
            {
                InstallVbCableOneClickAsync();
                return;
            }
            if (liveMicStreaming)
            {
                phoneMicManualActive = false;
                StopLiveMicStream(true);
            }
            else
            {
                if (GetActiveSessionsSnapshot().Count == 0)
                {
                    MessageBox.Show("尚未检测到已连接的手机，请先在手机打开极速远控并保持同一 Wi-Fi。", "手机虚拟麦克风");
                    return;
                }
                phoneMicManualActive = true;
                liveMicAppName = "语音转文字";
                UpdateLiveMicState();
            }
        }

        private void InstallVbCableOneClickAsync()
        {
            installingVbCable = true;
            RefreshVirtualMicButtonUi();
            AppendPreview("[一键安装虚拟声卡] 正在从官方下载 VB-Cable 驱动包...\r\n");
            Thread t = new Thread(new ThreadStart(delegate
            {
                try
                {
                    ServicePointManager.SecurityProtocol = (SecurityProtocolType)3072 | SecurityProtocolType.Tls;
                    string zipUrl = "";
                    try
                    {
                        using (WebClient wc = new WebClient())
                        {
                            wc.Headers.Add("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)");
                            string html = wc.DownloadString("https://vb-audio.com/Cable/");
                            int idx = html.IndexOf("VBCABLE_Driver_Pack", StringComparison.OrdinalIgnoreCase);
                            if (idx > 0)
                            {
                                int hrefStart = html.LastIndexOf("http", idx, StringComparison.OrdinalIgnoreCase);
                                int hrefEnd = html.IndexOf(".zip", idx, StringComparison.OrdinalIgnoreCase);
                                if (hrefStart >= 0 && hrefEnd > hrefStart && (hrefEnd - hrefStart) < 160)
                                {
                                    zipUrl = html.Substring(hrefStart, hrefEnd - hrefStart + 4);
                                }
                            }
                        }
                    }
                    catch { }

                    string[] candidates = new string[]
                    {
                        zipUrl,
                        "https://download.vb-audio.com/Download_CABLE/VBCABLE_Driver_Pack46.zip",
                        "https://download.vb-audio.com/Download_CABLE/VBCABLE_Driver_Pack45.zip",
                        "https://download.vb-audio.com/Download_CABLE/VBCABLE_Driver_Pack43.zip"
                    };

                    string tmpZip = Path.Combine(Path.GetTempPath(), "VBCABLE_Driver_Pack.zip");
                    string extractDir = Path.Combine(Path.GetTempPath(), "pockethub_vbcable");
                    bool downloaded = false;
                    for (int i = 0; i < candidates.Length; i++)
                    {
                        if (string.IsNullOrEmpty(candidates[i])) continue;
                        try
                        {
                            using (WebClient wc = new WebClient())
                            {
                                wc.Headers.Add("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)");
                                wc.DownloadFile(candidates[i], tmpZip);
                                if (File.Exists(tmpZip) && new FileInfo(tmpZip).Length > 200000)
                                {
                                    downloaded = true;
                                    break;
                                }
                            }
                        }
                        catch { }
                    }

                    if (!downloaded)
                    {
                        AppendPreview("[一键安装虚拟声卡] 自动下载失败，正在为你打开官网手动下载页...\r\n");
                        try { Process.Start("https://vb-audio.com/Cable/"); } catch { }
                        SafeUi(delegate { MessageBox.Show("网络暂时无法直连官方下载地址，已为你打开 VB-Cable 官网页面，下载解压后右键以管理员身份运行 VBCABLE_Setup_x64.exe 即可。", "一键安装虚拟声卡"); });
                        return;
                    }

                    AppendPreview("[一键安装虚拟声卡] 下载完成，正在解压并启动管理员安装向导...\r\n");
                    if (Directory.Exists(extractDir))
                    {
                        try { Directory.Delete(extractDir, true); } catch { }
                    }
                    Directory.CreateDirectory(extractDir);

                    ProcessStartInfo ps = new ProcessStartInfo();
                    ps.FileName = "powershell";
                    ps.Arguments = "-NoProfile -ExecutionPolicy Bypass -Command \"Expand-Archive -Path '" + tmpZip + "' -DestinationPath '" + extractDir + "' -Force\"";
                    ps.UseShellExecute = false;
                    ps.CreateNoWindow = true;
                    using (Process p = Process.Start(ps))
                    {
                        p.WaitForExit(15000);
                    }

                    string setupExe = Path.Combine(extractDir, Environment.Is64BitOperatingSystem ? "VBCABLE_Setup_x64.exe" : "VBCABLE_Setup.exe");
                    if (!File.Exists(setupExe))
                    {
                        string[] found = Directory.GetFiles(extractDir, "VBCABLE_Setup*.exe", SearchOption.AllDirectories);
                        for (int i = 0; i < found.Length; i++)
                        {
                            if (Environment.Is64BitOperatingSystem && found[i].IndexOf("x64", StringComparison.OrdinalIgnoreCase) >= 0)
                            {
                                setupExe = found[i];
                                break;
                            }
                            setupExe = found[i];
                        }
                    }

                    if (!File.Exists(setupExe))
                    {
                        AppendPreview("[一键安装虚拟声卡] 未在压缩包中找到安装程序，请前往官网下载。\r\n");
                        try { Process.Start("https://vb-audio.com/Cable/"); } catch { }
                        return;
                    }

                    ProcessStartInfo runSetup = new ProcessStartInfo();
                    runSetup.FileName = setupExe;
                    runSetup.WorkingDirectory = Path.GetDirectoryName(setupExe);
                    runSetup.UseShellExecute = true;
                    runSetup.Verb = "runas";
                    Process.Start(runSetup);

                    AppendPreview("[一键安装虚拟声卡] 已启动安装程序！请点击 Install Driver，装完后重启电脑即可自动生效。\r\n");
                }
                catch (Exception ex)
                {
                    AppendPreview("[一键安装虚拟声卡异常: " + ex.Message + "]\r\n");
                }
                finally
                {
                    installingVbCable = false;
                    RefreshVirtualMicButtonUi();
                }
            }));
            t.IsBackground = true;
            t.Start();
        }

        private void StopLiveMicStream(bool notifyPhones)
        {
            liveMicStreaming = false;
            CloseActiveMicTcp();
            if (notifyPhones)
            {
                BroadcastLineToAllPhones("{\"type\":\"mic_stream_cmd\",\"active\":false,\"app\":\"\"}");
            }
            RefreshVirtualMicButtonUi();
        }

        private void UpdateLiveMicState()
        {
            bool shouldBeActive = keepMicHot || pcMicAutoActive || phoneMicManualActive;
            if (shouldBeActive && !liveMicStreaming)
            {
                List<PhoneSession> sessions = GetActiveSessionsSnapshot();
                if (sessions.Count == 0) return;

                string cableName;
                int devId = VirtualMicPlayer.FindVirtualCableDeviceId(out cableName);
                if (devId < 0)
                {
                    if (!warnedNoVbCable)
                    {
                        warnedNoVbCable = true;
                        AppendPreview("[虚拟麦克风提示] 未检测到 VB-Cable 虚拟声卡，请直接点击上方橙色按钮「一键安装虚拟声卡」即可自动安装！\r\n");
                    }
                    BroadcastLineToAllPhones("{\"type\":\"mic_stream_status\",\"ok\":false,\"msg\":\"请在电脑端点「一键安装虚拟声卡」\"}");
                    RefreshVirtualMicButtonUi();
                    return;
                }

                liveMicStreaming = true;
                string app = string.IsNullOrEmpty(liveMicAppName) ? (keepMicHot ? "热待机·随时可说" : "语音转文字") : liveMicAppName;
                JavaScriptSerializer js = new JavaScriptSerializer();
                Dictionary<string, object> cmd = new Dictionary<string, object>();
                cmd["type"] = "mic_stream_cmd";
                cmd["active"] = true;
                cmd["app"] = app;
                BroadcastLineToAllPhones(js.Serialize(cmd));

                RefreshVirtualMicButtonUi();
                AppendPreview("[手机虚拟麦克风已开启(降噪+AGC优化) -> " + app + " (" + cableName + ")]\r\n");
                string targetPhoneIp = sessions[0].Ip;
                Thread t = new Thread(new ThreadStart(delegate { MicStreamReceiverWorker(targetPhoneIp, devId); }));
                t.IsBackground = true;
                t.Start();
            }
            else if (!shouldBeActive && liveMicStreaming)
            {
                AppendPreview("[电脑麦克风已关闭，手机收音自动停止]\r\n");
                StopLiveMicStream(true);
            }
        }

        private void PcMicUsageMonitorWorker()
        {
            RefreshVirtualMicButtonUi();
            bool lastDetected = false;
            int uiTick = 0;
            while (appRunning)
            {
                try
                {
                    string detectedApp;
                    bool nowInUse = DetectPcAppUsingMicrophone(out detectedApp);
                    if (nowInUse != lastDetected)
                    {
                        lastDetected = nowInUse;
                        pcMicAutoActive = nowInUse;
                        if (nowInUse)
                        {
                            liveMicAppName = detectedApp;
                        }
                        else
                        {
                            phoneMicManualActive = false;
                            phoneTriggeredImeHotkey = false;
                        }
                        UpdateLiveMicState();
                    }
                    else if ((keepMicHot || nowInUse) && !liveMicStreaming && GetActiveSessionsSnapshot().Count > 0)
                    {
                        if (keepMicHot && !nowInUse && string.IsNullOrEmpty(liveMicAppName)) liveMicAppName = "热待机·随时可说";
                        UpdateLiveMicState();
                    }
                }
                catch { }
                uiTick++;
                if (uiTick % 50 == 0) RefreshVirtualMicButtonUi();
                Thread.Sleep(60);
            }
        }

        private static bool ReadExactBytes(NetworkStream ns, byte[] buf, int count)
        {
            int offset = 0;
            while (offset < count)
            {
                int n = ns.Read(buf, offset, count - offset);
                if (n <= 0) return false;
                offset += n;
            }
            return true;
        }

        // 反向麦克风监听端口 8102：跨路由 NAT / 流量穿透时，手机主动推 PCM 音频流到电脑，解决小破机/华为语音波形不动问题！
        private void ReverseMicServerWorker()
        {
            TcpListener listener = null;
            try
            {
                listener = new TcpListener(IPAddress.Any, 8102);
                listener.Server.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true);
                listener.Start(8);
                while (appRunning)
                {
                    TcpClient incoming = null;
                    try { incoming = listener.AcceptTcpClient(); } catch { if (!appRunning) break; Thread.Sleep(200); continue; }
                    if (incoming == null) continue;
                    TcpClient captured = incoming;
                    Thread t = new Thread(new ThreadStart(delegate { HandleReverseMicClient(captured); }));
                    t.IsBackground = true;
                    t.Start();
                }
            }
            catch { }
            finally
            {
                if (listener != null) { try { listener.Stop(); } catch { } }
            }
        }

        private void HandleReverseMicClient(TcpClient tc)
        {
            using (VirtualMicPlayer player = new VirtualMicPlayer())
            {
                try
                {
                    tc.NoDelay = true;
                    tc.ReceiveBufferSize = 16384;
                    tc.ReceiveTimeout = 6000;
                    string cableName;
                    int devId = VirtualMicPlayer.FindVirtualCableDeviceId(out cableName);
                    if (devId < 0)
                    {
                        BroadcastLineToAllPhones("{\"type\":\"mic_stream_status\",\"ok\":false,\"msg\":\"请在电脑端点「一键安装虚拟声卡」\"}");
                        return;
                    }
                    lock (micTcpLock)
                    {
                        if (activeMicTcp != null && activeMicTcp != tc)
                        {
                            try { activeMicTcp.Close(); } catch { }
                        }
                        activeMicTcp = tc;
                    }
                    NetworkStream ns = tc.GetStream();
                    byte[] rateHdr = new byte[4];
                    if (!ReadExactBytes(ns, rateHdr, 4)) return;
                    int sampleRate = rateHdr[0] | (rateHdr[1] << 8) | (rateHdr[2] << 16) | (rateHdr[3] << 24);
                    if (sampleRate < 8000 || sampleRate > 48000) sampleRate = 16000;
                    if (!player.Open(devId, sampleRate)) return;
                    activeMicPlayer = player;
                    byte[] pcmBuf = new byte[1280];
                    while (appRunning && tc.Connected)
                    {
                        int n = ns.Read(pcmBuf, 0, pcmBuf.Length);
                        if (n <= 0) break;
                        player.WritePcm(pcmBuf, n);
                    }
                }
                catch { }
                finally
                {
                    lock (micTcpLock) { if (activeMicTcp == tc) activeMicTcp = null; }
                    if (activeMicPlayer == player) activeMicPlayer = null;
                    try { tc.Close(); } catch { }
                    player.Close();
                }
            }
        }

        private void MicStreamReceiverWorker(string phoneIp, int waveOutDevId)
        {
            using (VirtualMicPlayer player = new VirtualMicPlayer())
            {
                while (appRunning && liveMicStreaming)
                {
                    TcpClient tc = null;
                    try
                    {
                        tc = CreateDirectBypassVpnTcpClient(phoneIp);
                        tc.NoDelay = true;
                        tc.ReceiveBufferSize = 16384;
                        tc.ReceiveTimeout = 4000;
                        IAsyncResult ar = tc.BeginConnect(phoneIp, MIC_TCP_PORT, null, null);
                        if (!ar.AsyncWaitHandle.WaitOne(1200, false))
                        {
                            try { tc.Close(); } catch { }
                            Thread.Sleep(40);
                            continue;
                        }
                        tc.EndConnect(ar);
                        lock (micTcpLock)
                        {
                            if (!liveMicStreaming)
                            {
                                try { tc.Close(); } catch { }
                                return;
                            }
                            activeMicTcp = tc;
                        }

                        NetworkStream ns = tc.GetStream();
                        byte[] rateHdr = new byte[4];
                        if (!ReadExactBytes(ns, rateHdr, 4))
                        {
                            Thread.Sleep(40);
                            continue;
                        }
                        int sampleRate = rateHdr[0] | (rateHdr[1] << 8) | (rateHdr[2] << 16) | (rateHdr[3] << 24);
                        if (sampleRate < 8000 || sampleRate > 48000) sampleRate = 16000;

                        if (!player.Open(waveOutDevId, sampleRate))
                        {
                            AppendPreview("[虚拟麦克风打开失败，设备 ID=" + waveOutDevId + "]\r\n");
                            Thread.Sleep(500);
                            continue;
                        }
                        activeMicPlayer = player;

                        byte[] pcmBuf = new byte[1280];
                        while (appRunning && liveMicStreaming && tc.Connected)
                        {
                            int n = ns.Read(pcmBuf, 0, pcmBuf.Length);
                            if (n <= 0) break;
                            player.WritePcm(pcmBuf, n);
                        }
                    }
                    catch
                    {
                        if (liveMicStreaming) Thread.Sleep(50);
                    }
                    finally
                    {
                        lock (micTcpLock)
                        {
                            if (activeMicTcp == tc) activeMicTcp = null;
                        }
                        if (activeMicPlayer == player) activeMicPlayer = null;
                        if (tc != null) { try { tc.Close(); } catch { } }
                        player.Close();
                    }
                }
            }
        }

        private static string RunLocalWhisperIfAvailable(string wavPath)
        {
            try
            {
                string exeDir = Path.GetDirectoryName(Application.ExecutablePath);
                if (string.IsNullOrEmpty(exeDir)) return null;
                string wDir = Path.Combine(exeDir, "whisper");
                if (!Directory.Exists(wDir)) return null;

                string cli = Path.Combine(wDir, "whisper-cli.exe");
                if (!File.Exists(cli)) cli = Path.Combine(wDir, "main.exe");
                if (!File.Exists(cli)) return null;

                string[] models = Directory.GetFiles(wDir, "ggml-*.bin");
                if (models == null || models.Length == 0) return null;
                string model = models[0];
                for (int i = 0; i < models.Length; i++)
                {
                    if (models[i].IndexOf("small", StringComparison.OrdinalIgnoreCase) >= 0 ||
                        models[i].IndexOf("base", StringComparison.OrdinalIgnoreCase) >= 0)
                    {
                        model = models[i];
                        break;
                    }
                }

                ProcessStartInfo psi = new ProcessStartInfo();
                psi.FileName = cli;
                psi.Arguments = "-m \"" + model + "\" -l zh -nt -np --prompt \"以下是普通话中文句子。\" -f \"" + wavPath + "\"";
                psi.UseShellExecute = false;
                psi.RedirectStandardOutput = true;
                psi.RedirectStandardError = true;
                psi.CreateNoWindow = true;
                psi.StandardOutputEncoding = Encoding.UTF8;
                using (Process p = Process.Start(psi))
                {
                    string output = p.StandardOutput.ReadToEnd();
                    p.WaitForExit(20000);
                    if (!string.IsNullOrEmpty(output))
                    {
                        string cleaned = output.Replace("\r", " ").Replace("\n", " ").Trim();
                        while (cleaned.IndexOf("  ") >= 0) cleaned = cleaned.Replace("  ", " ");
                        return cleaned;
                    }
                }
                return "";
            }
            catch { return null; }
        }

        private void RecognizePhoneVoiceWavAsync(PhoneSession session, string b64Wav)
        {
            Thread t = new Thread(new ThreadStart(delegate
            {
                JavaScriptSerializer js = new JavaScriptSerializer();
                try
                {
                    byte[] wavBytes = Convert.FromBase64String(b64Wav);
                    if (wavBytes == null || wavBytes.Length < 100)
                    {
                        if (session != null) session.TrySendLine("{\"type\":\"voice_result\",\"ok\":false,\"text\":\"录音过短\"}");
                        return;
                    }
                    string wavPath = Path.Combine(Path.GetTempPath(), "pockethub_voice.wav");
                    File.WriteAllBytes(wavPath, wavBytes);
                    AppendPreview("[收到手机语音 " + (wavBytes.Length / 1024) + "KB，正在识别...]\r\n");

                    string text = "";
                    bool usedWhisper = false;
                    string whisperRes = RunLocalWhisperIfAvailable(wavPath);
                    if (whisperRes != null)
                    {
                        usedWhisper = true;
                        text = whisperRes.Trim();
                    }
                    else
                    {
                        System.Speech.Recognition.RecognizerInfo chosen = null;
                        foreach (System.Speech.Recognition.RecognizerInfo ri in System.Speech.Recognition.SpeechRecognitionEngine.InstalledRecognizers())
                        {
                            if (ri.Culture != null && ri.Culture.Name.StartsWith("zh", StringComparison.OrdinalIgnoreCase))
                            {
                                chosen = ri;
                                break;
                            }
                            if (chosen == null) chosen = ri;
                        }
                        if (chosen == null)
                        {
                            AppendPreview("[未找到本地 Whisper 或 Windows 中文语音包，请先用 CMD 一行安装 Whisper 离线包]\r\n");
                            if (session != null) session.TrySendLine("{\"type\":\"voice_result\",\"ok\":false,\"text\":\"电脑缺语音模型，请装Whisper\"}");
                            return;
                        }
                        StringBuilder sb = new StringBuilder();
                        using (System.Speech.Recognition.SpeechRecognitionEngine engine = new System.Speech.Recognition.SpeechRecognitionEngine(chosen))
                        {
                            engine.LoadGrammar(new System.Speech.Recognition.DictationGrammar());
                            engine.SetInputToWaveFile(wavPath);
                            engine.BabbleTimeout = TimeSpan.FromSeconds(4);
                            engine.InitialSilenceTimeout = TimeSpan.FromSeconds(4);
                            engine.EndSilenceTimeout = TimeSpan.FromMilliseconds(600);
                            while (true)
                            {
                                System.Speech.Recognition.RecognitionResult res = engine.Recognize();
                                if (res == null) break;
                                if (!string.IsNullOrEmpty(res.Text)) sb.Append(res.Text);
                            }
                        }
                        text = sb.ToString().Trim();
                    }

                    if (!string.IsNullOrEmpty(text))
                    {
                        lock (win32InputLock)
                        {
                            EnsureLockedFocusBeforeTyping();
                            Win32Input.ApplyDiff(0, text);
                        }
                        AppendPreview("[语音上屏(" + (usedWhisper ? "Whisper" : "Win语音") + ")] " + text + "\r\n");
                        Dictionary<string, object> reply = new Dictionary<string, object>();
                        reply["type"] = "voice_result";
                        reply["ok"] = true;
                        reply["text"] = text;
                        if (session != null) session.TrySendLine(js.Serialize(reply));
                    }
                    else
                    {
                        AppendPreview("[语音识别为空(" + (usedWhisper ? "Whisper" : "Win自带引擎精度较低，建议装Whisper") + ")]\r\n");
                        if (session != null) session.TrySendLine("{\"type\":\"voice_result\",\"ok\":false,\"text\":\"" + (usedWhisper ? "未听清请再说一遍" : "Win自带引擎未识别，建议装Whisper") + "\"}");
                    }
                }
                catch (Exception ex)
                {
                    AppendPreview("[语音识别异常: " + ex.Message + "]\r\n");
                    if (session != null) session.TrySendLine("{\"type\":\"voice_result\",\"ok\":false,\"text\":\"电脑语音引擎异常\"}");
                }
            }));
            t.IsBackground = true;
            t.Start();
        }

        private readonly HashSet<string> legacyOtaCheckedKeys = new HashSet<string>();

        // 电脑端作为代理：帮 Android 2.3.5 老手机代查/代下 GitHub 最新包，回报版本状态并走局域网 HTTP 推送安装
        private void CheckAndPushLegacyPhoneUpdateAsync(PhoneSession session, int httpPort, int phoneVerCode, bool autoPush, bool manualForce, string target)
        {
            if (session == null || string.IsNullOrEmpty(session.Ip) || phoneVerCode < 0) return;
            string phoneIp = session.Ip;
            if (!manualForce)
            {
                string dedupKey = phoneIp + "|" + (target ?? "") + "|" + phoneVerCode;
                lock (legacyOtaCheckedKeys)
                {
                    if (!legacyOtaCheckedKeys.Add(dedupKey)) return;
                }
            }
            Thread t = new Thread(new ThreadStart(delegate
            {
                try
                {
                    if (!manualForce) Thread.Sleep(1800);
                    ServicePointManager.SecurityProtocol = (SecurityProtocolType)3072 | SecurityProtocolType.Tls;
                    string body = DownloadStringWithFallback(LEGACY_VERSION_JSON_MIRROR, LEGACY_VERSION_JSON_MIRROR2);
                    if (string.IsNullOrEmpty(body))
                    {
                        body = DownloadStringWithFallback(LEGACY_VERSION_JSON_DIRECT, LEGACY_VERSION_JSON_MIRROR);
                    }
                    if (string.IsNullOrEmpty(body))
                    {
                        if (manualForce) session.TrySendLine("{\"type\":\"legacy_ota_status\",\"ok\":false,\"hasUpdate\":false,\"msg\":\"暂时连不上更新服务器\"}");
                        return;
                    }

                    JavaScriptSerializer json = new JavaScriptSerializer();
                    Dictionary<string, object> obj = json.Deserialize<Dictionary<string, object>>(body);
                    if (obj == null || !obj.ContainsKey("versionCode")) return;

                    int remoteCode = Convert.ToInt32(obj["versionCode"]);
                    string remoteName = obj.ContainsKey("versionName") ? Convert.ToString(obj["versionName"]) : ("v" + remoteCode);
                    string apkUrl = obj.ContainsKey("apkUrl") ? Convert.ToString(obj["apkUrl"]) : "";
                    if (string.Equals(target, "retroai", StringComparison.OrdinalIgnoreCase) && obj.ContainsKey("retroAiApkUrl"))
                    {
                        if (obj.ContainsKey("retroAiVersionCode")) remoteCode = Convert.ToInt32(obj["retroAiVersionCode"]);
                        if (obj.ContainsKey("retroAiVersionName")) remoteName = Convert.ToString(obj["retroAiVersionName"]);
                        apkUrl = Convert.ToString(obj["retroAiApkUrl"]);
                    }
                    else if (string.Equals(target, "retroclock", StringComparison.OrdinalIgnoreCase) && obj.ContainsKey("retroClockApkUrl"))
                    {
                        if (obj.ContainsKey("retroClockVersionCode")) remoteCode = Convert.ToInt32(obj["retroClockVersionCode"]);
                        if (obj.ContainsKey("retroClockVersionName")) remoteName = Convert.ToString(obj["retroClockVersionName"]);
                        apkUrl = Convert.ToString(obj["retroClockApkUrl"]);
                    }
                    else if (string.Equals(target, "retroupdater", StringComparison.OrdinalIgnoreCase))
                    {
                        if (obj.ContainsKey("retroUpdaterVersionCode")) remoteCode = Convert.ToInt32(obj["retroUpdaterVersionCode"]);
                        if (obj.ContainsKey("retroUpdaterVersionName")) remoteName = Convert.ToString(obj["retroUpdaterVersionName"]);
                        if (obj.ContainsKey("retroUpdaterApkUrl")) apkUrl = Convert.ToString(obj["retroUpdaterApkUrl"]);
                    }
                    bool hasUpd = (remoteCode > 0 && remoteCode > phoneVerCode && !string.IsNullOrEmpty(apkUrl));

                    Dictionary<string, object> st = new Dictionary<string, object>();
                    st["type"] = "legacy_ota_status";
                    st["ok"] = true;
                    st["hasUpdate"] = hasUpd;
                    st["latestCode"] = remoteCode;
                    st["latestName"] = remoteName;
                    st["pushing"] = (hasUpd && autoPush);
                    session.TrySendLine(json.Serialize(st));

                    if (!hasUpd || !autoPush) return;

                    byte[] apkBytes = DownloadBytesWithFallback(
                        "https://gh-proxy.com/" + apkUrl,
                        "https://ghfast.top/" + apkUrl,
                        apkUrl
                    );
                    if (apkBytes == null || apkBytes.Length < 4096) return;

                    string uploadUrl = "http://" + phoneIp + ":" + httpPort + "/ota_upload";
                    HttpWebRequest req = (HttpWebRequest)WebRequest.Create(uploadUrl);
                    req.Method = "POST";
                    req.ContentType = "application/vnd.android.package-archive";
                    req.ContentLength = apkBytes.Length;
                    req.Timeout = 10000;
                    using (Stream reqStream = req.GetRequestStream())
                    {
                        reqStream.Write(apkBytes, 0, apkBytes.Length);
                    }
                    using (HttpWebResponse resp = (HttpWebResponse)req.GetResponse())
                    {
                        if (resp.StatusCode == HttpStatusCode.OK)
                        {
                            AppendPreview("[已向老手机 " + phoneIp + " 推送自动更新 v" + remoteName + "]\r\n");
                        }
                    }
                }
                catch { }
            }));
            t.IsBackground = true;
            t.Start();
        }

        private static byte[] DownloadBytesWithFallback(string url1, string url2, string url3)
        {
            string[] urls = new string[] { url1, url2, url3 };
            for (int i = 0; i < urls.Length; i++)
            {
                try
                {
                    using (WebClient wc = new WebClient())
                    {
                        wc.Headers.Add("User-Agent", "PocketHubInput/1.0");
                        byte[] data = wc.DownloadData(urls[i]);
                        if (data != null && data.Length > 4096) return data;
                    }
                }
                catch { }
            }
            return null;
        }

        private static string DownloadStringWithFallback(string url1, string url2)
        {
            string[] urls = new string[] { url1, url2 };
            for (int i = 0; i < urls.Length; i++)
            {
                try
                {
                    using (WebClient wc = new WebClient())
                    {
                        wc.Encoding = Encoding.UTF8;
                        wc.Headers.Add("User-Agent", "PocketHubInput/1.0");
                        return wc.DownloadString(urls[i]);
                    }
                }
                catch { }
            }
            return null;
        }

        private static bool DownloadFileWithFallback(string url1, string url2, string dest)
        {
            string[] urls = new string[] { url1, url2 };
            for (int i = 0; i < urls.Length; i++)
            {
                try
                {
                    using (WebClient wc = new WebClient())
                    {
                        wc.Headers.Add("User-Agent", "PocketHubInput/1.0");
                        wc.DownloadFile(urls[i], dest);
                        if (new FileInfo(dest).Length > 10000) return true;
                    }
                }
                catch { }
            }
            return false;
        }
    }

    internal static class Program
    {
        private static Mutex singleMutex;

        [STAThread]
        private static void Main(string[] args)
        {
            bool createdNew;
            singleMutex = new Mutex(true, "Local\\PocketHubInput_SingleInstance", out createdNew);
            if (!createdNew)
            {
                return;
            }
            bool trayMode = false;
            if (args != null)
            {
                for (int i = 0; i < args.Length; i++)
                {
                    if (args[i] == "--tray") trayMode = true;
                }
            }
            try { Win32Input.SetProcessDPIAware(); } catch { }
            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            Application.Run(new MainForm(trayMode));
            GC.KeepAlive(singleMutex);
        }
    }
}
