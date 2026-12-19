using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading;
using System.Web.Script.Serialization;
using System.Windows.Forms;
using Microsoft.Win32;

namespace PocketHubInput
{
    internal static class Win32Input
    {
        private const uint INPUT_MOUSE = 0;
        private const uint INPUT_KEYBOARD = 1;
        private const uint MOUSEEVENTF_WHEEL = 0x0800;
        private const uint KEYEVENTF_KEYUP = 0x0002;
        private const uint KEYEVENTF_UNICODE = 0x0004;

        private const ushort VK_BACK = 0x08;
        private const ushort VK_TAB = 0x09;
        private const ushort VK_RETURN = 0x0D;
        private const ushort VK_CONTROL = 0x11;
        private const ushort VK_ESCAPE = 0x1B;
        private const ushort VK_A = 0x41;
        private const ushort VK_C = 0x43;
        private const ushort VK_V = 0x56;
        private const ushort VK_Z = 0x5A;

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

        [DllImport("user32.dll", SetLastError = true)]
        private static extern uint SendInput(uint nInputs, INPUT[] pInputs, int cbSize);

        private static INPUT MakeVk(ushort vk, bool keyUp)
        {
            INPUT inp = new INPUT();
            inp.type = INPUT_KEYBOARD;
            inp.u.ki.wVk = vk;
            inp.u.ki.wScan = 0;
            inp.u.ki.dwFlags = keyUp ? KEYEVENTF_KEYUP : 0;
            inp.u.ki.time = 0;
            inp.u.ki.dwExtraInfo = IntPtr.Zero;
            return inp;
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

        public static void SendSpecialKey(string code)
        {
            if (string.IsNullOrEmpty(code)) return;
            List<INPUT> list = new List<INPUT>();
            string upper = code.ToUpperInvariant();
            if (upper == "ENTER")
            {
                list.Add(MakeVk(VK_RETURN, false));
                list.Add(MakeVk(VK_RETURN, true));
            }
            else if (upper == "BACKSPACE")
            {
                list.Add(MakeVk(VK_BACK, false));
                list.Add(MakeVk(VK_BACK, true));
            }
            else if (upper == "TAB")
            {
                list.Add(MakeVk(VK_TAB, false));
                list.Add(MakeVk(VK_TAB, true));
            }
            else if (upper == "ESC")
            {
                list.Add(MakeVk(VK_ESCAPE, false));
                list.Add(MakeVk(VK_ESCAPE, true));
            }
            else if (upper == "SELECT_ALL")
            {
                list.Add(MakeVk(VK_CONTROL, false));
                list.Add(MakeVk(VK_A, false));
                list.Add(MakeVk(VK_A, true));
                list.Add(MakeVk(VK_CONTROL, true));
            }
            else if (upper == "UNDO")
            {
                list.Add(MakeVk(VK_CONTROL, false));
                list.Add(MakeVk(VK_Z, false));
                list.Add(MakeVk(VK_Z, true));
                list.Add(MakeVk(VK_CONTROL, true));
            }
            else if (upper == "COPY")
            {
                list.Add(MakeVk(VK_CONTROL, false));
                list.Add(MakeVk(VK_C, false));
                list.Add(MakeVk(VK_C, true));
                list.Add(MakeVk(VK_CONTROL, true));
            }
            else if (upper == "PASTE")
            {
                list.Add(MakeVk(VK_CONTROL, false));
                list.Add(MakeVk(VK_V, false));
                list.Add(MakeVk(VK_V, true));
                list.Add(MakeVk(VK_CONTROL, true));
            }
            Dispatch(list);
        }
    }

    internal class MainForm : Form
    {
        private const int CURRENT_VERSION_CODE = 3;
        private const string CURRENT_VERSION_NAME = "1.0.2";
        private const int DEFAULT_TCP_PORT = 8099;
        private const int UDP_DISCOVERY_PORT = 18921;
        private const string RUN_REG_PATH = @"Software\Microsoft\Windows\CurrentVersion\Run";
        private const string RUN_REG_NAME = "PocketHubInput";
        private const string VERSION_JSON_MIRROR = "https://gh-proxy.com/https://github.com/cc1106065-ops/pocket-hub/releases/latest/download/version.json";
        private const string VERSION_JSON_DIRECT = "https://github.com/cc1106065-ops/pocket-hub/releases/latest/download/version.json";

        private readonly string configPath;
        private readonly bool startMinimized;

        private Label lblStatus;
        private TextBox txtIp;
        private Button btnConnect;
        private Button btnPause;
        private Button btnUpdate;
        private CheckBox chkAutoStart;
        private CheckBox chkTopMost;
        private TextBox txtPreview;
        private NotifyIcon trayIcon;

        private volatile bool appRunning = true;
        private volatile bool syncPaused = false;
        private volatile bool isConnected = false;
        private volatile string targetIp = "";
        private volatile int targetPort = DEFAULT_TCP_PORT;
        private TcpClient activeTcp;
        private readonly object tcpLock = new object();
        private bool forceExit = false;

        public MainForm(bool trayMode)
        {
            startMinimized = trayMode;
            string exeDir = Path.GetDirectoryName(Application.ExecutablePath);
            configPath = Path.Combine(exeDir ?? ".", "pockethub_pc_input.cfg");

            InitUi();
            InitTray();
            LoadConfigAndAutoStart();
            StartBackgroundWorkers();

            if (startMinimized)
            {
                this.WindowState = FormWindowState.Minimized;
                this.ShowInTaskbar = false;
                this.Opacity = 0;
            }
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
            this.Size = new Size(386, 248);
            this.FormBorderStyle = FormBorderStyle.FixedSingle;
            this.MaximizeBox = false;
            this.StartPosition = FormStartPosition.CenterScreen;
            this.BackColor = Color.FromArgb(15, 23, 42);
            this.ForeColor = Color.FromArgb(241, 245, 249);
            this.Font = new Font("Microsoft YaHei UI", 9.5f);
            this.TopMost = true;

            lblStatus = new Label();
            lblStatus.Text = "正在自动搜索局域网内的极客中枢手机...";
            lblStatus.Location = new Point(14, 12);
            lblStatus.Size = new Size(356, 24);
            lblStatus.ForeColor = Color.FromArgb(251, 191, 36);
            lblStatus.Font = new Font("Microsoft YaHei UI", 10f, FontStyle.Bold);
            this.Controls.Add(lblStatus);

            Label lblIpTitle = new Label();
            lblIpTitle.Text = "手机 IP:";
            lblIpTitle.Visible = false; lblIpTitle.Location = new Point(14, 46);
            lblIpTitle.Size = new Size(58, 24);
            lblIpTitle.ForeColor = Color.FromArgb(148, 163, 184);
            this.Controls.Add(lblIpTitle);

            txtIp = new TextBox();
            txtIp.Visible = false; txtIp.Location = new Point(74, 43);
            txtIp.Size = new Size(192, 26);
            txtIp.BackColor = Color.FromArgb(30, 41, 59);
            txtIp.ForeColor = Color.White;
            txtIp.BorderStyle = BorderStyle.FixedSingle;
            this.Controls.Add(txtIp);

            btnConnect = new Button();
            btnConnect.Text = "连接 / 重连";
            btnConnect.Visible = false; btnConnect.Location = new Point(274, 42);
            btnConnect.Size = new Size(96, 28);
            btnConnect.FlatStyle = FlatStyle.Flat;
            btnConnect.BackColor = Color.FromArgb(2, 132, 199);
            btnConnect.ForeColor = Color.White;
            btnConnect.FlatAppearance.BorderSize = 0;
            btnConnect.Click += delegate { ManualConnect(); };
            this.Controls.Add(btnConnect);

            btnPause = new Button();
            btnPause.Text = "接收中（点此暂停）";
            btnPause.Location = new Point(14, 44);
            btnPause.Size = new Size(172, 30);
            btnPause.FlatStyle = FlatStyle.Flat;
            btnPause.BackColor = Color.FromArgb(5, 150, 105);
            btnPause.ForeColor = Color.White;
            btnPause.FlatAppearance.BorderSize = 0;
            btnPause.Click += delegate { TogglePause(); };
            this.Controls.Add(btnPause);

            btnUpdate = new Button();
            btnUpdate.Text = "检查新版本";
            btnUpdate.Location = new Point(192, 44);
            btnUpdate.Size = new Size(166, 30);
            btnUpdate.FlatStyle = FlatStyle.Flat;
            btnUpdate.BackColor = Color.FromArgb(51, 65, 85);
            btnUpdate.ForeColor = Color.White;
            btnUpdate.FlatAppearance.BorderSize = 0;
            btnUpdate.Click += delegate { CheckUpdateAsync(true); };
            this.Controls.Add(btnUpdate);

            chkAutoStart = new CheckBox();
            chkAutoStart.Text = "开机默认后台自启动";
            chkAutoStart.Location = new Point(14, 82);
            chkAutoStart.Size = new Size(180, 24);
            chkAutoStart.ForeColor = Color.FromArgb(226, 232, 240);
            chkAutoStart.CheckedChanged += delegate { ApplyAutoStartRegistry(chkAutoStart.Checked); };
            this.Controls.Add(chkAutoStart);

            chkTopMost = new CheckBox();
            chkTopMost.Text = "窗口置顶";
            chkTopMost.Location = new Point(206, 82);
            chkTopMost.Size = new Size(120, 24);
            chkTopMost.Checked = true;
            chkTopMost.ForeColor = Color.FromArgb(226, 232, 240);
            chkTopMost.CheckedChanged += delegate { this.TopMost = chkTopMost.Checked; };
            this.Controls.Add(chkTopMost);

            txtPreview = new TextBox();
            txtPreview.Location = new Point(14, 112);
            txtPreview.Size = new Size(344, 88);
            txtPreview.Multiline = true;
            txtPreview.ReadOnly = true;
            txtPreview.ScrollBars = ScrollBars.Vertical;
            txtPreview.BackColor = Color.FromArgb(30, 41, 59);
            txtPreview.ForeColor = Color.FromArgb(203, 213, 225);
            txtPreview.BorderStyle = BorderStyle.FixedSingle;
            txtPreview.Text = "提示：鼠标点在电脑任意输入框（微信/浏览器/文档），手机打开「极客中枢 -> 电脑实时同步输入」，直接打字或用语音麦克风即可零延迟同步上屏。";
            this.Controls.Add(txtPreview);
        }

        private void InitTray()
        {
            ContextMenuStrip menu = new ContextMenuStrip();
            menu.Items.Add("显示窗口", null, delegate { ShowFromTray(); });
            menu.Items.Add("暂停 / 恢复同步", null, delegate { TogglePause(); });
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

        private void LoadConfigAndAutoStart()
        {
            bool firstRun = !File.Exists(configPath);
            if (!firstRun)
            {
                try
                {
                    string savedIp = File.ReadAllText(configPath, Encoding.UTF8).Trim();
                    if (!string.IsNullOrEmpty(savedIp))
                    {
                        targetIp = savedIp;
                        txtIp.Text = savedIp;
                    }
                }
                catch { }
            }

            bool regEnabled = IsAutoStartRegistered();
            if (firstRun && !regEnabled)
            {
                ApplyAutoStartRegistry(true);
                regEnabled = true;
                try { File.WriteAllText(configPath, targetIp ?? "", Encoding.UTF8); } catch { }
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

        private void SaveIpConfig(string ip)
        {
            try { File.WriteAllText(configPath, ip, Encoding.UTF8); } catch { }
        }

        private void ManualConnect()
        {
            string raw = txtIp.Text.Trim();
            if (string.IsNullOrEmpty(raw))
            {
                UpdateStatus("请输入手机 IP，或确保手机在同一 Wi-Fi 下自动发现", Color.FromArgb(251, 191, 36));
                return;
            }
            string ip = raw;
            int port = DEFAULT_TCP_PORT;
            int colon = raw.IndexOf(':');
            if (colon > 0)
            {
                ip = raw.Substring(0, colon).Trim();
                int parsedPort;
                if (int.TryParse(raw.Substring(colon + 1).Trim(), out parsedPort))
                {
                    port = parsedPort;
                }
            }
            targetIp = ip;
            targetPort = port;
            SaveIpConfig(ip);
            CloseActiveTcp();
            UpdateStatus("正在连接 " + ip + ":" + port + "...", Color.FromArgb(56, 189, 248));
        }

        private void CloseActiveTcp()
        {
            lock (tcpLock)
            {
                if (activeTcp != null)
                {
                    try { activeTcp.Close(); } catch { }
                    activeTcp = null;
                }
            }
        }

        private void StartBackgroundWorkers()
        {
            Thread udpThread = new Thread(UdpDiscoveryWorker);
            udpThread.IsBackground = true;
            udpThread.Start();

            Thread tcpThread = new Thread(TcpClientWorker);
            tcpThread.IsBackground = true;
            tcpThread.Start();

            Thread updateThread = new Thread(new ThreadStart(delegate
            {
                Thread.Sleep(5000);
                CheckUpdateAsync(false);
            }));
            updateThread.IsBackground = true;
            updateThread.Start();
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
                udp.Client.ReceiveTimeout = 1500;
            }
            catch
            {
                try
                {
                    udp = new UdpClient(0);
                    udp.EnableBroadcast = true;
                    udp.Client.ReceiveTimeout = 1500;
                }
                catch { return; }
            }

            byte[] probe = Encoding.UTF8.GetBytes("POCKETHUB_INPUT_DISCOVER");
            IPEndPoint bcast = new IPEndPoint(IPAddress.Broadcast, UDP_DISCOVERY_PORT);

            while (appRunning)
            {
                if (!isConnected)
                {
                    try { udp.Send(probe, probe.Length, bcast); } catch { }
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
                            int foundPort = DEFAULT_TCP_PORT;
                            int.TryParse(parts[2].Trim(), out foundPort);
                            if (!string.IsNullOrEmpty(foundIp) && foundIp != "127.0.0.1")
                            {
                                bool changed = (targetIp != foundIp || targetPort != foundPort);
                                targetIp = foundIp;
                                targetPort = foundPort;
                                if (changed)
                                {
                                    SaveIpConfig(foundIp);
                                    SafeUi(delegate { txtIp.Text = foundIp; });
                                }
                            }
                        }
                    }
                }
                catch { }
            }
            try { udp.Close(); } catch { }
        }

        private void TcpClientWorker()
        {
            JavaScriptSerializer json = new JavaScriptSerializer();
            while (appRunning)
            {
                string ip = targetIp;
                int port = targetPort;
                if (string.IsNullOrEmpty(ip))
                {
                    Thread.Sleep(500);
                    continue;
                }

                TcpClient client = null;
                try
                {
                    client = new TcpClient();
                    client.NoDelay = true;
                    IAsyncResult ar = client.BeginConnect(ip, port, null, null);
                    if (!ar.AsyncWaitHandle.WaitOne(2500, false))
                    {
                        client.Close();
                        throw new TimeoutException("Connect timeout");
                    }
                    client.EndConnect(ar);
                    client.NoDelay = true;

                    lock (tcpLock) { activeTcp = client; }
                    isConnected = true;
                    UpdateStatus("● 已直连手机 · 超低延迟同步中", Color.FromArgb(52, 211, 153));

                    NetworkStream stream = client.GetStream();
                    stream.ReadTimeout = 12000;
                    StreamReader reader = new StreamReader(stream, Encoding.UTF8);
                    StreamWriter writer = new StreamWriter(stream, new UTF8Encoding(false));
                    writer.AutoFlush = true;

                    while (appRunning && client.Connected)
                    {
                        string line = reader.ReadLine();
                        if (line == null) break;
                        line = line.Trim();
                        if (line.Length == 0) continue;

                        Dictionary<string, object> obj = null;
                        try { obj = json.Deserialize<Dictionary<string, object>>(line); } catch { }
                        if (obj == null || !obj.ContainsKey("type")) continue;

                        string type = Convert.ToString(obj["type"]);
                        if (type == "ping")
                        {
                            try { writer.WriteLine("{\"type\":\"pong\"}"); } catch { break; }
                        }
                        else if (type == "diff")
                        {
                            if (syncPaused) continue;
                            int del = obj.ContainsKey("del") ? Convert.ToInt32(obj["del"]) : 0;
                            string ins = obj.ContainsKey("ins") ? Convert.ToString(obj["ins"]) : "";
                            Win32Input.ApplyDiff(del, ins);
                            if (!string.IsNullOrEmpty(ins))
                            {
                                AppendPreview(ins);
                            }
                        }
                        else if (type == "key")
                        {
                            if (syncPaused) continue;
                            string code = obj.ContainsKey("code") ? Convert.ToString(obj["code"]) : "";
                            Win32Input.SendSpecialKey(code);
                        }
                        else if (type == "scroll")
                        {
                            if (syncPaused) continue;
                            int dy = obj.ContainsKey("dy") ? Convert.ToInt32(obj["dy"]) : 0;
                            Win32Input.SendMouseWheel(dy);
                        }
                    }
                }
                catch
                {
                    // Auto reconnect silently
                }
                finally
                {
                    isConnected = false;
                    CloseActiveTcp();
                    if (appRunning)
                    {
                        UpdateStatus("○ 正在自动直连手机...", Color.FromArgb(251, 191, 36));
                        Thread.Sleep(1200);
                    }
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

        private void CheckUpdateAsync(bool manual)
        {
            Thread t = new Thread(new ThreadStart(delegate
            {
                try
                {
                    ServicePointManager.SecurityProtocol = (SecurityProtocolType)3072 | SecurityProtocolType.Tls;
                    string body = DownloadStringWithFallback(VERSION_JSON_MIRROR, VERSION_JSON_DIRECT);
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
                        UpdateStatus("发现电脑端新版本 v" + remoteName + "，正在下载更新...", Color.FromArgb(56, 189, 248));
                        string curExe = Application.ExecutablePath;
                        string newExe = curExe + ".new";
                        string mirrorExe = "https://gh-proxy.com/" + exeUrl;
                        if (DownloadFileWithFallback(mirrorExe, exeUrl, newExe))
                        {
                            string batPath = Path.Combine(Path.GetTempPath(), "pockethub_self_update.cmd");
                            string bat = "@echo off\r\n" +
                                         "timeout /t 1 /nobreak >nul\r\n" +
                                         "move /y \"" + newExe + "\" \"" + curExe + "\" >nul\r\n" +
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
            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            Application.Run(new MainForm(trayMode));
            GC.KeepAlive(singleMutex);
        }
    }
}
