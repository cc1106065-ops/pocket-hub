using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.IO;
using System.IO.Compression;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Security.Principal;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Windows.Forms;

namespace PocketLink
{
    static class Program
    {
        public const string APP_NAME = "极客联机 PocketLink";
        public const string VERSION_NAME = "1.0.0";
        public const int VERSION_CODE = 100;

        [STAThread]
        static void Main(string[] args)
        {
            try
            {
                ServicePointManager.SecurityProtocol = (SecurityProtocolType)3072 | SecurityProtocolType.Tls | (SecurityProtocolType)768;
            }
            catch { }

            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            Application.Run(new MainForm());
        }

        public static bool IsAdministrator()
        {
            try
            {
                WindowsIdentity id = WindowsIdentity.GetCurrent();
                WindowsPrincipal principal = new WindowsPrincipal(id);
                return principal.IsInRole(WindowsBuiltInRole.Administrator);
            }
            catch
            {
                return false;
            }
        }

        public static void RestartAsAdmin()
        {
            try
            {
                ProcessStartInfo psi = new ProcessStartInfo();
                psi.FileName = Application.ExecutablePath;
                psi.UseShellExecute = true;
                psi.Verb = "runas";
                Process.Start(psi);
                Application.Exit();
            }
            catch (Exception ex)
            {
                MessageBox.Show("需要管理员权限才能创建虚拟网卡和放行防火墙：\r\n" + ex.Message,
                    APP_NAME, MessageBoxButtons.OK, MessageBoxIcon.Warning);
            }
        }
    }

    public class RoundedPanel : Panel
    {
        public int CornerRadius = 10;
        public Color BorderColor = Color.FromArgb(31, 45, 74);
        public Color FillColor = Color.FromArgb(19, 28, 49);

        public RoundedPanel()
        {
            this.DoubleBuffered = true;
            this.BackColor = Color.Transparent;
        }

        protected override void OnPaint(PaintEventArgs e)
        {
            e.Graphics.SmoothingMode = SmoothingMode.AntiAlias;
            Rectangle rect = new Rectangle(0, 0, this.Width - 1, this.Height - 1);
            using (GraphicsPath path = CreateRoundPath(rect, CornerRadius))
            using (SolidBrush br = new SolidBrush(FillColor))
            using (Pen pen = new Pen(BorderColor, 1f))
            {
                e.Graphics.FillPath(br, path);
                e.Graphics.DrawPath(pen, path);
            }
            base.OnPaint(e);
        }

        public static GraphicsPath CreateRoundPath(Rectangle r, int radius)
        {
            int d = radius * 2;
            GraphicsPath gp = new GraphicsPath();
            gp.AddArc(r.X, r.Y, d, d, 180, 90);
            gp.AddArc(r.Right - d, r.Y, d, d, 270, 90);
            gp.AddArc(r.Right - d, r.Bottom - d, d, d, 0, 90);
            gp.AddArc(r.X, r.Bottom - d, d, d, 90, 90);
            gp.CloseFigure();
            return gp;
        }
    }

    public class PillButton : Button
    {
        public Color NormalBg = Color.FromArgb(37, 99, 235);
        public Color HoverBg = Color.FromArgb(59, 130, 246);
        public Color BorderCol = Color.Transparent;
        public int Radius = 8;
        private bool isHover = false;

        public PillButton()
        {
            this.FlatStyle = FlatStyle.Flat;
            this.FlatAppearance.BorderSize = 0;
            this.ForeColor = Color.White;
            this.Cursor = Cursors.Hand;
            this.DoubleBuffered = true;
        }

        protected override void OnMouseEnter(EventArgs e)
        {
            isHover = true;
            Invalidate();
            base.OnMouseEnter(e);
        }

        protected override void OnMouseLeave(EventArgs e)
        {
            isHover = false;
            Invalidate();
            base.OnMouseLeave(e);
        }

        protected override void OnPaint(PaintEventArgs e)
        {
            e.Graphics.SmoothingMode = SmoothingMode.AntiAlias;
            Color bg = this.Enabled ? (isHover ? HoverBg : NormalBg) : Color.FromArgb(51, 65, 85);
            Rectangle rect = new Rectangle(0, 0, this.Width - 1, this.Height - 1);
            using (GraphicsPath path = RoundedPanel.CreateRoundPath(rect, Radius))
            using (SolidBrush br = new SolidBrush(bg))
            {
                e.Graphics.FillPath(br, path);
                if (BorderCol != Color.Transparent)
                {
                    using (Pen pen = new Pen(BorderCol, 1f))
                    {
                        e.Graphics.DrawPath(pen, path);
                    }
                }
            }
            TextFormatFlags flags = TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter | TextFormatFlags.EndEllipsis;
            Color txtCol = this.Enabled ? this.ForeColor : Color.FromArgb(148, 163, 184);
            TextRenderer.DrawText(e.Graphics, this.Text, this.Font, rect, txtCol, flags);
        }
    }

    public class LatencyGraphPanel : Panel
    {
        private readonly List<int> samples = new List<int>();
        private const int MAX_SAMPLES = 40;

        public LatencyGraphPanel()
        {
            this.DoubleBuffered = true;
            this.BackColor = Color.FromArgb(11, 17, 32);
        }

        public void AddSample(int ms)
        {
            samples.Add(ms);
            while (samples.Count > MAX_SAMPLES) samples.RemoveAt(0);
            Invalidate();
        }

        public void ClearSamples()
        {
            samples.Clear();
            Invalidate();
        }

        protected override void OnPaint(PaintEventArgs e)
        {
            Graphics g = e.Graphics;
            g.SmoothingMode = SmoothingMode.AntiAlias;
            Rectangle r = new Rectangle(0, 0, this.Width - 1, this.Height - 1);

            using (GraphicsPath bgPath = RoundedPanel.CreateRoundPath(r, 8))
            using (SolidBrush bgBr = new SolidBrush(Color.FromArgb(11, 17, 32)))
            using (Pen borderPen = new Pen(Color.FromArgb(30, 41, 59), 1f))
            {
                g.FillPath(bgBr, bgPath);
                g.DrawPath(borderPen, bgPath);
            }

            int padL = 8, padR = 8, padT = 10, padB = 10;
            int w = this.Width - padL - padR;
            int h = this.Height - padT - padB;
            if (w <= 10 || h <= 10) return;

            int maxScale = 120;
            for (int i = 0; i < samples.Count; i++)
            {
                if (samples[i] > maxScale) maxScale = Math.Min(500, samples[i] + 20);
            }

            // Reference lines at 30ms and 80ms
            DrawRefLine(g, padL, padT, w, h, 30, maxScale, Color.FromArgb(40, 16, 185, 129), "30ms");
            DrawRefLine(g, padL, padT, w, h, 80, maxScale, Color.FromArgb(40, 245, 158, 11), "80ms");

            if (samples.Count < 2)
            {
                using (Font f = new Font("Microsoft YaHei UI", 8.5f))
                {
                    TextRenderer.DrawText(g, "连接后自动绘制实时延迟曲线 (每秒刷新)", f, r,
                        Color.FromArgb(100, 116, 139),
                        TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter);
                }
                return;
            }

            PointF[] pts = new PointF[samples.Count];
            for (int i = 0; i < samples.Count; i++)
            {
                float x = padL + (float)i * w / (MAX_SAMPLES - 1);
                int val = samples[i];
                if (val < 0) val = maxScale;
                float ratio = Math.Min(1f, (float)val / maxScale);
                float y = padT + h - ratio * h;
                pts[i] = new PointF(x, y);
            }

            int latest = samples[samples.Count - 1];
            Color lineCol = (latest >= 0 && latest <= 40) ? Color.FromArgb(16, 185, 129)
                : ((latest > 40 && latest <= 90) ? Color.FromArgb(245, 158, 11)
                : Color.FromArgb(239, 68, 68));

            using (GraphicsPath area = new GraphicsPath())
            {
                area.AddLines(pts);
                area.AddLine(pts[pts.Length - 1].X, padT + h, pts[0].X, padT + h);
                area.CloseFigure();
                using (LinearGradientBrush lgb = new LinearGradientBrush(
                    new Rectangle(padL, padT, w, h),
                    Color.FromArgb(70, lineCol),
                    Color.FromArgb(5, lineCol),
                    LinearGradientMode.Vertical))
                {
                    g.FillPath(lgb, area);
                }
            }

            using (Pen p = new Pen(lineCol, 2f))
            {
                g.DrawLines(p, pts);
            }
        }

        private void DrawRefLine(Graphics g, int padL, int padT, int w, int h, int ms, int maxScale, Color col, string lbl)
        {
            if (ms > maxScale) return;
            float y = padT + h - ((float)ms / maxScale) * h;
            using (Pen pen = new Pen(col, 1f))
            {
                pen.DashStyle = DashStyle.Dash;
                g.DrawLine(pen, padL, y, padL + w, y);
            }
            using (Font f = new Font("Consolas", 7.5f))
            using (SolidBrush br = new SolidBrush(Color.FromArgb(100, 116, 139)))
            {
                g.DrawString(lbl, f, br, padL + 2, y - 11);
            }
        }
    }

    public class MainForm : Form
    {
        private const string EASYTIER_VERSION = "v2.6.4";
        private static readonly string[] EASYTIER_URLS = new string[]
        {
            "https://gh-proxy.com/https://github.com/EasyTier/EasyTier/releases/download/v2.6.4/easytier-windows-x86_64-v2.6.4.zip",
            "https://github.com/EasyTier/EasyTier/releases/download/v2.6.4/easytier-windows-x86_64-v2.6.4.zip"
        };

        private const string HOST_VIRTUAL_IP = "10.126.126.1";

        private readonly string appDataDir;
        private readonly string coreDir;
        private readonly string configFile;

        // State
        private int activeMode = 0; // 0 = P2P Room (EasyTier), 1 = LAN / Radmin Direct
        private bool isHostRole = true;
        private bool p2pRunning = false;
        private Process easyTierProc = null;
        private string activePeerIpToPing = "";
        private int pingSentCount = 0;
        private int pingLostCount = 0;
        private int pingMinMs = 9999;
        private int pingMaxMs = 0;
        private long pingSumMs = 0;
        private int pingOkCount = 0;
        private bool isDownloadingCore = false;

        // UI Controls
        private PillButton btnModeP2P;
        private PillButton btnModeLan;
        private PillButton btnAdminBadge;

        private PillButton btnRoleHost;
        private PillButton btnRoleFriend;

        // P2P Mode controls
        private Panel panelP2P;
        private Label lblRoomTitle;
        private TextBox txtRoomCode;
        private PillButton btnRandomRoom;
        private PillButton btnCopyRoom;
        private ComboBox cmbRelayNode;
        private Label lblMyVirtualIp;
        private PillButton btnCopyHostIp;
        private PillButton btnStartStopP2P;
        private Label lblCoreStatus;

        // LAN / Radmin Mode controls
        private Panel panelLan;
        private ComboBox cmbLocalIps;
        private PillButton btnRefreshIps;
        private PillButton btnCopyLocalIp;
        private Label lblTargetIpLabel;
        private TextBox txtFriendTargetIp;
        private TextBox txtTestPort;
        private PillButton btnLanPingToggle;
        private PillButton btnLanPortTest;
        private PillButton btnFirewallAllow;

        // Right Telemetry Card
        private Label lblPingValue;
        private Label lblPingUnit;
        private Label lblPingQuality;
        private Label lblRouteType;
        private Label lblPingStats;
        private LatencyGraphPanel pingGraph;
        private ListBox lstPeers;

        // Bottom Game Launcher Card
        private TextBox txtGameDir;
        private PillButton btnBrowseGame;
        private PillButton btnRunHostSrv;
        private PillButton btnStopHostSrv;
        private PillButton btnRunFwBat;
        private PillButton btnLaunchGame;
        private TextBox txtLog;

        private System.Windows.Forms.Timer monitorTimer;
        private bool monitorBusy = false;

        public MainForm()
        {
            appDataDir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "PocketLink");
            coreDir = Path.Combine(appDataDir, "core_" + EASYTIER_VERSION);
            configFile = Path.Combine(appDataDir, "config.ini");
            try { Directory.CreateDirectory(appDataDir); } catch { }

            BuildUi();
            LoadConfig();
            RefreshCoreStatus();
            RefreshLocalIps();
            UpdateModeAndRoleUi();

            monitorTimer = new System.Windows.Forms.Timer();
            monitorTimer.Interval = 1000;
            monitorTimer.Tick += MonitorTimer_Tick;
            monitorTimer.Start();

            this.FormClosing += MainForm_FormClosing;
        }

        private void BuildUi()
        {
            this.Text = Program.APP_NAME + " v" + Program.VERSION_NAME + " — 低延迟通用局域网联机平台";
            this.Size = new Size(880, 660);
            this.MinimumSize = new Size(860, 640);
            this.StartPosition = FormStartPosition.CenterScreen;
            this.BackColor = Color.FromArgb(11, 17, 32);
            this.ForeColor = Color.FromArgb(241, 245, 249);
            this.Font = new Font("Microsoft YaHei UI", 9.5f);
            this.DoubleBuffered = true;

            // === 1. Top Header Bar ===
            Panel header = new Panel();
            header.Dock = DockStyle.Top;
            header.Height = 58;
            header.BackColor = Color.FromArgb(15, 23, 42);
            header.Padding = new Padding(16, 10, 16, 10);
            this.Controls.Add(header);

            Label lblBrand = new Label();
            lblBrand.Text = "⚡ 极客联机 PocketLink";
            lblBrand.Font = new Font("Microsoft YaHei UI", 13.5f, FontStyle.Bold);
            lblBrand.ForeColor = Color.White;
            lblBrand.AutoSize = true;
            lblBrand.Location = new Point(16, 15);
            header.Controls.Add(lblBrand);

            Label lblVer = new Label();
            lblVer.Text = "v" + Program.VERSION_NAME;
            lblVer.Font = new Font("Consolas", 8.5f, FontStyle.Bold);
            lblVer.ForeColor = Color.FromArgb(96, 165, 250);
            lblVer.AutoSize = true;
            lblVer.Location = new Point(238, 22);
            header.Controls.Add(lblVer);

            btnModeP2P = new PillButton();
            btnModeP2P.Text = "⚡ 房间号免装直连 (P2P)";
            btnModeP2P.Size = new Size(195, 34);
            btnModeP2P.Location = new Point(310, 12);
            btnModeP2P.Font = new Font("Microsoft YaHei UI", 9f, FontStyle.Bold);
            btnModeP2P.Click += delegate { activeMode = 0; UpdateModeAndRoleUi(); };
            header.Controls.Add(btnModeP2P);

            btnModeLan = new PillButton();
            btnModeLan.Text = "🌐 同Wi-Fi / Radmin模式";
            btnModeLan.Size = new Size(185, 34);
            btnModeLan.Location = new Point(513, 12);
            btnModeLan.Font = new Font("Microsoft YaHei UI", 9f, FontStyle.Bold);
            btnModeLan.Click += delegate { activeMode = 1; UpdateModeAndRoleUi(); };
            header.Controls.Add(btnModeLan);

            btnAdminBadge = new PillButton();
            btnAdminBadge.Size = new Size(125, 30);
            btnAdminBadge.Location = new Point(725, 14);
            btnAdminBadge.Font = new Font("Microsoft YaHei UI", 8.5f, FontStyle.Bold);
            btnAdminBadge.Radius = 14;
            if (Program.IsAdministrator())
            {
                btnAdminBadge.Text = "● 管理员就绪";
                btnAdminBadge.NormalBg = Color.FromArgb(6, 78, 59);
                btnAdminBadge.HoverBg = Color.FromArgb(6, 95, 70);
                btnAdminBadge.ForeColor = Color.FromArgb(110, 231, 183);
            }
            else
            {
                btnAdminBadge.Text = "⚠ 点击提权";
                btnAdminBadge.NormalBg = Color.FromArgb(120, 53, 15);
                btnAdminBadge.HoverBg = Color.FromArgb(146, 64, 14);
                btnAdminBadge.ForeColor = Color.FromArgb(253, 230, 138);
                btnAdminBadge.Click += delegate { Program.RestartAsAdmin(); };
            }
            header.Controls.Add(btnAdminBadge);

            // === 2. Role Switcher Bar ===
            Panel roleBar = new Panel();
            roleBar.Location = new Point(16, 70);
            roleBar.Size = new Size(832, 46);
            roleBar.BackColor = Color.Transparent;
            this.Controls.Add(roleBar);

            btnRoleHost = new PillButton();
            btnRoleHost.Text = "👑 我是房主（创建房间 · 给朋友连）";
            btnRoleHost.Size = new Size(410, 42);
            btnRoleHost.Location = new Point(0, 2);
            btnRoleHost.Font = new Font("Microsoft YaHei UI", 10.5f, FontStyle.Bold);
            btnRoleHost.Click += delegate
            {
                if (p2pRunning) { Log("请先断开当前房间再切换身份。"); return; }
                isHostRole = true;
                UpdateModeAndRoleUi();
            };
            roleBar.Controls.Add(btnRoleHost);

            btnRoleFriend = new PillButton();
            btnRoleFriend.Text = "🎮 我是朋友（加入房间 · 连房主）";
            btnRoleFriend.Size = new Size(410, 42);
            btnRoleFriend.Location = new Point(422, 2);
            btnRoleFriend.Font = new Font("Microsoft YaHei UI", 10.5f, FontStyle.Bold);
            btnRoleFriend.Click += delegate
            {
                if (p2pRunning) { Log("请先断开当前房间再切换身份。"); return; }
                isHostRole = false;
                UpdateModeAndRoleUi();
            };
            roleBar.Controls.Add(btnRoleFriend);

            // === 3. Left Main Card (Connection & Room) ===
            RoundedPanel leftCard = new RoundedPanel();
            leftCard.Location = new Point(16, 126);
            leftCard.Size = new Size(430, 316);
            this.Controls.Add(leftCard);

            // 3A. P2P Panel
            panelP2P = new Panel();
            panelP2P.Location = new Point(14, 14);
            panelP2P.Size = new Size(402, 288);
            panelP2P.BackColor = Color.Transparent;
            leftCard.Controls.Add(panelP2P);

            lblRoomTitle = new Label();
            lblRoomTitle.Text = "6 位专属房间号（双方填同一个号即可免装直连）";
            lblRoomTitle.ForeColor = Color.FromArgb(148, 163, 184);
            lblRoomTitle.Font = new Font("Microsoft YaHei UI", 9f);
            lblRoomTitle.AutoSize = true;
            lblRoomTitle.Location = new Point(2, 2);
            panelP2P.Controls.Add(lblRoomTitle);

            txtRoomCode = new TextBox();
            txtRoomCode.Text = GenerateRoomCode();
            txtRoomCode.Font = new Font("Consolas", 17f, FontStyle.Bold);
            txtRoomCode.BackColor = Color.FromArgb(11, 17, 32);
            txtRoomCode.ForeColor = Color.FromArgb(96, 165, 250);
            txtRoomCode.BorderStyle = BorderStyle.FixedSingle;
            txtRoomCode.TextAlign = HorizontalAlignment.Center;
            txtRoomCode.Location = new Point(2, 26);
            txtRoomCode.Size = new Size(195, 36);
            panelP2P.Controls.Add(txtRoomCode);

            btnRandomRoom = new PillButton();
            btnRandomRoom.Text = "🎲 换号";
            btnRandomRoom.Size = new Size(92, 36);
            btnRandomRoom.Location = new Point(206, 26);
            btnRandomRoom.NormalBg = Color.FromArgb(30, 41, 59);
            btnRandomRoom.HoverBg = Color.FromArgb(51, 65, 85);
            btnRandomRoom.Click += delegate { txtRoomCode.Text = GenerateRoomCode(); };
            panelP2P.Controls.Add(btnRandomRoom);

            btnCopyRoom = new PillButton();
            btnCopyRoom.Text = "📋 复制号";
            btnCopyRoom.Size = new Size(96, 36);
            btnCopyRoom.Location = new Point(304, 26);
            btnCopyRoom.NormalBg = Color.FromArgb(30, 41, 59);
            btnCopyRoom.HoverBg = Color.FromArgb(51, 65, 85);
            btnCopyRoom.Click += delegate
            {
                string code = txtRoomCode.Text.Trim();
                if (code.Length > 0)
                {
                    Clipboard.SetText(code);
                    Log("已复制房间号：" + code + "（发给朋友填进去即可）");
                }
            };
            panelP2P.Controls.Add(btnCopyRoom);

            Label lblNode = new Label();
            lblNode.Text = "打洞加速节点（自动优先 P2P 直连，低延迟优先）";
            lblNode.ForeColor = Color.FromArgb(148, 163, 184);
            lblNode.AutoSize = true;
            lblNode.Location = new Point(2, 74);
            panelP2P.Controls.Add(lblNode);

            cmbRelayNode = new ComboBox();
            cmbRelayNode.DropDownStyle = ComboBoxStyle.DropDownList;
            cmbRelayNode.BackColor = Color.FromArgb(11, 17, 32);
            cmbRelayNode.ForeColor = Color.White;
            cmbRelayNode.Location = new Point(2, 98);
            cmbRelayNode.Size = new Size(398, 28);
            cmbRelayNode.Items.Add("国内双节点极速打洞（推荐 · 自动选最低延迟）");
            cmbRelayNode.Items.Add("节点 1：public.easytier.top:11010");
            cmbRelayNode.Items.Add("节点 2：public2.easytier.cn:54321");
            cmbRelayNode.SelectedIndex = 0;
            panelP2P.Controls.Add(cmbRelayNode);

            RoundedPanel ipBox = new RoundedPanel();
            ipBox.FillColor = Color.FromArgb(11, 17, 32);
            ipBox.BorderColor = Color.FromArgb(30, 58, 138);
            ipBox.Location = new Point(2, 136);
            ipBox.Size = new Size(398, 52);
            panelP2P.Controls.Add(ipBox);

            lblMyVirtualIp = new Label();
            lblMyVirtualIp.Text = "游戏内填写的房主 IP：10.126.126.1";
            lblMyVirtualIp.Font = new Font("Microsoft YaHei UI", 9.5f, FontStyle.Bold);
            lblMyVirtualIp.ForeColor = Color.FromArgb(110, 231, 183);
            lblMyVirtualIp.Location = new Point(12, 16);
            lblMyVirtualIp.Size = new Size(275, 22);
            ipBox.Controls.Add(lblMyVirtualIp);

            btnCopyHostIp = new PillButton();
            btnCopyHostIp.Text = "📋 复制 IP";
            btnCopyHostIp.Size = new Size(92, 30);
            btnCopyHostIp.Location = new Point(296, 11);
            btnCopyHostIp.NormalBg = Color.FromArgb(6, 95, 70);
            btnCopyHostIp.HoverBg = Color.FromArgb(5, 150, 105);
            btnCopyHostIp.Click += delegate
            {
                Clipboard.SetText(HOST_VIRTUAL_IP);
                Log("已复制联机 IP：" + HOST_VIRTUAL_IP + "（在我的世界/火线精英/任意局域网游戏里直接粘贴）");
            };
            ipBox.Controls.Add(btnCopyHostIp);

            btnStartStopP2P = new PillButton();
            btnStartStopP2P.Text = "🚀 一键创建房间并开始加速";
            btnStartStopP2P.Font = new Font("Microsoft YaHei UI", 11f, FontStyle.Bold);
            btnStartStopP2P.Size = new Size(398, 46);
            btnStartStopP2P.Location = new Point(2, 200);
            btnStartStopP2P.NormalBg = Color.FromArgb(37, 99, 235);
            btnStartStopP2P.HoverBg = Color.FromArgb(59, 130, 246);
            btnStartStopP2P.Click += BtnStartStopP2P_Click;
            panelP2P.Controls.Add(btnStartStopP2P);

            lblCoreStatus = new Label();
            lblCoreStatus.Text = "P2P 内核状态：检查中...";
            lblCoreStatus.ForeColor = Color.FromArgb(148, 163, 184);
            lblCoreStatus.Font = new Font("Microsoft YaHei UI", 8.5f);
            lblCoreStatus.Location = new Point(2, 256);
            lblCoreStatus.Size = new Size(398, 24);
            panelP2P.Controls.Add(lblCoreStatus);

            // 3B. LAN / Radmin Panel
            panelLan = new Panel();
            panelLan.Location = new Point(14, 14);
            panelLan.Size = new Size(402, 288);
            panelLan.BackColor = Color.Transparent;
            panelLan.Visible = false;
            leftCard.Controls.Add(panelLan);

            Label lblLanIp = new Label();
            lblLanIp.Text = "本机可用联机 IP（优先识别 Radmin 26.x / 局域网 192.168.x）";
            lblLanIp.ForeColor = Color.FromArgb(148, 163, 184);
            lblLanIp.AutoSize = true;
            lblLanIp.Location = new Point(2, 2);
            panelLan.Controls.Add(lblLanIp);

            cmbLocalIps = new ComboBox();
            cmbLocalIps.DropDownStyle = ComboBoxStyle.DropDownList;
            cmbLocalIps.BackColor = Color.FromArgb(11, 17, 32);
            cmbLocalIps.ForeColor = Color.FromArgb(110, 231, 183);
            cmbLocalIps.Font = new Font("Consolas", 10f, FontStyle.Bold);
            cmbLocalIps.Location = new Point(2, 26);
            cmbLocalIps.Size = new Size(256, 28);
            panelLan.Controls.Add(cmbLocalIps);

            btnRefreshIps = new PillButton();
            btnRefreshIps.Text = "🔄";
            btnRefreshIps.Size = new Size(42, 28);
            btnRefreshIps.Location = new Point(264, 26);
            btnRefreshIps.NormalBg = Color.FromArgb(30, 41, 59);
            btnRefreshIps.HoverBg = Color.FromArgb(51, 65, 85);
            btnRefreshIps.Click += delegate { RefreshLocalIps(); Log("已刷新本机网卡地址。"); };
            panelLan.Controls.Add(btnRefreshIps);

            btnCopyLocalIp = new PillButton();
            btnCopyLocalIp.Text = "📋 复制";
            btnCopyLocalIp.Size = new Size(88, 28);
            btnCopyLocalIp.Location = new Point(312, 26);
            btnCopyLocalIp.NormalBg = Color.FromArgb(6, 95, 70);
            btnCopyLocalIp.HoverBg = Color.FromArgb(5, 150, 105);
            btnCopyLocalIp.Click += delegate
            {
                string ip = GetSelectedLocalIp();
                if (ip.Length > 0)
                {
                    Clipboard.SetText(ip);
                    Log("已复制本机 IP：" + ip);
                }
            };
            panelLan.Controls.Add(btnCopyLocalIp);

            lblTargetIpLabel = new Label();
            lblTargetIpLabel.Text = "对方 / 房主 IP 地址（实时测延迟 & 端口连通性）";
            lblTargetIpLabel.ForeColor = Color.FromArgb(148, 163, 184);
            lblTargetIpLabel.AutoSize = true;
            lblTargetIpLabel.Location = new Point(2, 74);
            panelLan.Controls.Add(lblTargetIpLabel);

            txtFriendTargetIp = new TextBox();
            txtFriendTargetIp.Text = "26.0.0.1";
            txtFriendTargetIp.Font = new Font("Consolas", 12f, FontStyle.Bold);
            txtFriendTargetIp.BackColor = Color.FromArgb(11, 17, 32);
            txtFriendTargetIp.ForeColor = Color.White;
            txtFriendTargetIp.BorderStyle = BorderStyle.FixedSingle;
            txtFriendTargetIp.Location = new Point(2, 98);
            txtFriendTargetIp.Size = new Size(256, 30);
            panelLan.Controls.Add(txtFriendTargetIp);

            txtTestPort = new TextBox();
            txtTestPort.Text = "25565";
            txtTestPort.Font = new Font("Consolas", 11f);
            txtTestPort.BackColor = Color.FromArgb(11, 17, 32);
            txtTestPort.ForeColor = Color.FromArgb(148, 163, 184);
            txtTestPort.BorderStyle = BorderStyle.FixedSingle;
            txtTestPort.Location = new Point(264, 98);
            txtTestPort.Size = new Size(64, 30);
            panelLan.Controls.Add(txtTestPort);

            btnLanPortTest = new PillButton();
            btnLanPortTest.Text = "测端口";
            btnLanPortTest.Size = new Size(68, 30);
            btnLanPortTest.Location = new Point(332, 98);
            btnLanPortTest.NormalBg = Color.FromArgb(30, 41, 59);
            btnLanPortTest.HoverBg = Color.FromArgb(51, 65, 85);
            btnLanPortTest.Click += BtnLanPortTest_Click;
            panelLan.Controls.Add(btnLanPortTest);

            btnLanPingToggle = new PillButton();
            btnLanPingToggle.Text = "📡 开始实时监测对方延迟";
            btnLanPingToggle.Font = new Font("Microsoft YaHei UI", 10.5f, FontStyle.Bold);
            btnLanPingToggle.Size = new Size(398, 44);
            btnLanPingToggle.Location = new Point(2, 146);
            btnLanPingToggle.Click += BtnLanPingToggle_Click;
            panelLan.Controls.Add(btnLanPingToggle);

            btnFirewallAllow = new PillButton();
            btnFirewallAllow.Text = "🛡 一键放行 Windows 防火墙（防朋友连不上）";
            btnFirewallAllow.Font = new Font("Microsoft YaHei UI", 9.5f, FontStyle.Bold);
            btnFirewallAllow.Size = new Size(398, 40);
            btnFirewallAllow.Location = new Point(2, 204);
            btnFirewallAllow.NormalBg = Color.FromArgb(30, 58, 138);
            btnFirewallAllow.HoverBg = Color.FromArgb(37, 99, 235);
            btnFirewallAllow.Click += BtnFirewallAllow_Click;
            panelLan.Controls.Add(btnFirewallAllow);

            Label lblLanTip = new Label();
            lblLanTip.Text = "适用：同 Wi-Fi 局域网 / Radmin VPN（我的世界、火线精英、泰拉瑞亚等）";
            lblLanTip.ForeColor = Color.FromArgb(100, 116, 139);
            lblLanTip.Font = new Font("Microsoft YaHei UI", 8.5f);
            lblLanTip.Location = new Point(2, 256);
            lblLanTip.Size = new Size(398, 22);
            panelLan.Controls.Add(lblLanTip);

            // === 4. Right Telemetry Card (Live Latency + Sparkline + Peers) ===
            RoundedPanel rightCard = new RoundedPanel();
            rightCard.Location = new Point(458, 126);
            rightCard.Size = new Size(390, 316);
            this.Controls.Add(rightCard);

            Label lblTelTitle = new Label();
            lblTelTitle.Text = "实时联机延迟监测";
            lblTelTitle.ForeColor = Color.FromArgb(148, 163, 184);
            lblTelTitle.Font = new Font("Microsoft YaHei UI", 9f, FontStyle.Bold);
            lblTelTitle.AutoSize = true;
            lblTelTitle.Location = new Point(16, 14);
            rightCard.Controls.Add(lblTelTitle);

            lblRouteType = new Label();
            lblRouteType.Text = "待连接";
            lblRouteType.Font = new Font("Microsoft YaHei UI", 8.5f, FontStyle.Bold);
            lblRouteType.ForeColor = Color.FromArgb(148, 163, 184);
            lblRouteType.TextAlign = ContentAlignment.MiddleRight;
            lblRouteType.Location = new Point(180, 12);
            lblRouteType.Size = new Size(194, 22);
            rightCard.Controls.Add(lblRouteType);

            lblPingValue = new Label();
            lblPingValue.Text = "--";
            lblPingValue.Font = new Font("Consolas", 34f, FontStyle.Bold);
            lblPingValue.ForeColor = Color.FromArgb(148, 163, 184);
            lblPingValue.AutoSize = true;
            lblPingValue.Location = new Point(14, 36);
            rightCard.Controls.Add(lblPingValue);

            lblPingUnit = new Label();
            lblPingUnit.Text = "ms";
            lblPingUnit.Font = new Font("Consolas", 13f, FontStyle.Bold);
            lblPingUnit.ForeColor = Color.FromArgb(100, 116, 139);
            lblPingUnit.AutoSize = true;
            lblPingUnit.Location = new Point(132, 64);
            rightCard.Controls.Add(lblPingUnit);

            lblPingQuality = new Label();
            lblPingQuality.Text = "等待进入房间";
            lblPingQuality.Font = new Font("Microsoft YaHei UI", 10f, FontStyle.Bold);
            lblPingQuality.ForeColor = Color.FromArgb(148, 163, 184);
            lblPingQuality.TextAlign = ContentAlignment.MiddleRight;
            lblPingQuality.Location = new Point(195, 58);
            lblPingQuality.Size = new Size(179, 26);
            rightCard.Controls.Add(lblPingQuality);

            lblPingStats = new Label();
            lblPingStats.Text = "最低 --ms  |  平均 --ms  |  丢包 0%";
            lblPingStats.Font = new Font("Microsoft YaHei UI", 8.5f);
            lblPingStats.ForeColor = Color.FromArgb(100, 116, 139);
            lblPingStats.Location = new Point(16, 94);
            lblPingStats.Size = new Size(358, 20);
            rightCard.Controls.Add(lblPingStats);

            pingGraph = new LatencyGraphPanel();
            pingGraph.Location = new Point(16, 118);
            pingGraph.Size = new Size(358, 86);
            rightCard.Controls.Add(pingGraph);

            Label lblPeersTitle = new Label();
            lblPeersTitle.Text = "房间在线成员 / 路由状态";
            lblPeersTitle.ForeColor = Color.FromArgb(148, 163, 184);
            lblPeersTitle.Font = new Font("Microsoft YaHei UI", 8.5f);
            lblPeersTitle.AutoSize = true;
            lblPeersTitle.Location = new Point(16, 212);
            rightCard.Controls.Add(lblPeersTitle);

            lstPeers = new ListBox();
            lstPeers.BackColor = Color.FromArgb(11, 17, 32);
            lstPeers.ForeColor = Color.FromArgb(203, 213, 225);
            lstPeers.BorderStyle = BorderStyle.FixedSingle;
            lstPeers.Font = new Font("Consolas", 8.8f);
            lstPeers.Location = new Point(16, 234);
            lstPeers.Size = new Size(358, 68);
            lstPeers.Items.Add("暂无在线成员（启动房间后自动显示朋友 IP 与 P2P 状态）");
            rightCard.Controls.Add(lstPeers);

            // === 5. Bottom Universal Game Launcher Card ===
            RoundedPanel gameCard = new RoundedPanel();
            gameCard.Location = new Point(16, 454);
            gameCard.Size = new Size(832, 152);
            this.Controls.Add(gameCard);

            Label lblGameTitle = new Label();
            lblGameTitle.Text = "🎮 通用游戏快捷启动区（支持火线精英 / 我的世界 / 迷你世界 / 任意局域网游戏）";
            lblGameTitle.ForeColor = Color.FromArgb(148, 163, 184);
            lblGameTitle.Font = new Font("Microsoft YaHei UI", 9f, FontStyle.Bold);
            lblGameTitle.AutoSize = true;
            lblGameTitle.Location = new Point(14, 10);
            gameCard.Controls.Add(lblGameTitle);

            txtGameDir = new TextBox();
            txtGameDir.BackColor = Color.FromArgb(11, 17, 32);
            txtGameDir.ForeColor = Color.FromArgb(226, 232, 240);
            txtGameDir.BorderStyle = BorderStyle.FixedSingle;
            txtGameDir.Font = new Font("Microsoft YaHei UI", 9f);
            txtGameDir.Location = new Point(14, 34);
            txtGameDir.Size = new Size(466, 26);
            gameCard.Controls.Add(txtGameDir);

            btnBrowseGame = new PillButton();
            btnBrowseGame.Text = "📂 选游戏目录";
            btnBrowseGame.Size = new Size(106, 26);
            btnBrowseGame.Location = new Point(486, 34);
            btnBrowseGame.NormalBg = Color.FromArgb(30, 41, 59);
            btnBrowseGame.HoverBg = Color.FromArgb(51, 65, 85);
            btnBrowseGame.Font = new Font("Microsoft YaHei UI", 8.5f);
            btnBrowseGame.Click += BtnBrowseGame_Click;
            gameCard.Controls.Add(btnBrowseGame);

            btnRunHostSrv = new PillButton();
            btnRunHostSrv.Text = "▶ 启联机服";
            btnRunHostSrv.Size = new Size(84, 26);
            btnRunHostSrv.Location = new Point(598, 34);
            btnRunHostSrv.NormalBg = Color.FromArgb(6, 95, 70);
            btnRunHostSrv.HoverBg = Color.FromArgb(5, 150, 105);
            btnRunHostSrv.Font = new Font("Microsoft YaHei UI", 8.5f, FontStyle.Bold);
            btnRunHostSrv.Click += delegate { RunGameScript("启动联机服.bat", false); };
            gameCard.Controls.Add(btnRunHostSrv);

            btnStopHostSrv = new PillButton();
            btnStopHostSrv.Text = "⏹ 停服";
            btnStopHostSrv.Size = new Size(64, 26);
            btnStopHostSrv.Location = new Point(688, 34);
            btnStopHostSrv.NormalBg = Color.FromArgb(127, 29, 29);
            btnStopHostSrv.HoverBg = Color.FromArgb(185, 28, 28);
            btnStopHostSrv.Font = new Font("Microsoft YaHei UI", 8.5f, FontStyle.Bold);
            btnStopHostSrv.Click += delegate { RunGameScript("停止服务器.bat", false); };
            gameCard.Controls.Add(btnStopHostSrv);

            btnLaunchGame = new PillButton();
            btnLaunchGame.Text = "🎮 进游戏";
            btnLaunchGame.Size = new Size(64, 26);
            btnLaunchGame.Location = new Point(756, 34);
            btnLaunchGame.NormalBg = Color.FromArgb(37, 99, 235);
            btnLaunchGame.HoverBg = Color.FromArgb(59, 130, 246);
            btnLaunchGame.Font = new Font("Microsoft YaHei UI", 8.5f, FontStyle.Bold);
            btnLaunchGame.Click += BtnLaunchGame_Click;
            gameCard.Controls.Add(btnLaunchGame);

            btnRunFwBat = new PillButton();
            btnRunFwBat.Visible = false;

            txtLog = new TextBox();
            txtLog.Multiline = true;
            txtLog.ReadOnly = true;
            txtLog.ScrollBars = ScrollBars.Vertical;
            txtLog.BackColor = Color.FromArgb(11, 17, 32);
            txtLog.ForeColor = Color.FromArgb(148, 163, 184);
            txtLog.BorderStyle = BorderStyle.FixedSingle;
            txtLog.Font = new Font("Consolas", 8.5f);
            txtLog.Location = new Point(14, 68);
            txtLog.Size = new Size(804, 72);
            gameCard.Controls.Add(txtLog);

            Log("极客联机 PocketLink v" + Program.VERSION_NAME + " 已就绪。默认「房间号免装直连」支持双方无需 Radmin，6 位房间号直接 P2P 低延迟联机。");
        }

        private string GenerateRoomCode()
        {
            Random r = new Random(Guid.NewGuid().GetHashCode());
            return r.Next(100000, 999999).ToString();
        }

        private void UpdateModeAndRoleUi()
        {
            panelP2P.Visible = (activeMode == 0);
            panelLan.Visible = (activeMode == 1);

            btnModeP2P.NormalBg = (activeMode == 0) ? Color.FromArgb(37, 99, 235) : Color.FromArgb(30, 41, 59);
            btnModeP2P.HoverBg = (activeMode == 0) ? Color.FromArgb(59, 130, 246) : Color.FromArgb(51, 65, 85);
            btnModeLan.NormalBg = (activeMode == 1) ? Color.FromArgb(37, 99, 235) : Color.FromArgb(30, 41, 59);
            btnModeLan.HoverBg = (activeMode == 1) ? Color.FromArgb(59, 130, 246) : Color.FromArgb(51, 65, 85);
            btnModeP2P.Invalidate();
            btnModeLan.Invalidate();

            btnRoleHost.NormalBg = isHostRole ? Color.FromArgb(16, 185, 129) : Color.FromArgb(30, 41, 59);
            btnRoleHost.HoverBg = isHostRole ? Color.FromArgb(5, 150, 105) : Color.FromArgb(51, 65, 85);
            btnRoleFriend.NormalBg = !isHostRole ? Color.FromArgb(37, 99, 235) : Color.FromArgb(30, 41, 59);
            btnRoleFriend.HoverBg = !isHostRole ? Color.FromArgb(59, 130, 246) : Color.FromArgb(51, 65, 85);
            btnRoleHost.Invalidate();
            btnRoleFriend.Invalidate();

            if (isHostRole)
            {
                lblRoomTitle.Text = "房主房间号（点「复制号」发给朋友，双方填同一个号）";
                btnRandomRoom.Visible = true;
                lblMyVirtualIp.Text = "开服填此 IP：" + HOST_VIRTUAL_IP;
                if (!p2pRunning)
                {
                    btnStartStopP2P.Text = "🚀 一键创建房间并启动 P2P 直连";
                    btnStartStopP2P.NormalBg = Color.FromArgb(16, 185, 129);
                    btnStartStopP2P.HoverBg = Color.FromArgb(5, 150, 105);
                }
            }
            else
            {
                lblRoomTitle.Text = "输入房主发给你的 6 位房间号，点下方按钮直接连上";
                btnRandomRoom.Visible = false;
                lblMyVirtualIp.Text = "进游戏填房主 IP：" + HOST_VIRTUAL_IP;
                if (!p2pRunning)
                {
                    btnStartStopP2P.Text = "🚀 加入房间并连接房主";
                    btnStartStopP2P.NormalBg = Color.FromArgb(37, 99, 235);
                    btnStartStopP2P.HoverBg = Color.FromArgb(59, 130, 246);
                }
            }
            btnStartStopP2P.Invalidate();
        }

        private string GetEasyTierCoreExe()
        {
            return Path.Combine(coreDir, "easytier-core.exe");
        }

        private string GetEasyTierCliExe()
        {
            return Path.Combine(coreDir, "easytier-cli.exe");
        }

        private void RefreshCoreStatus()
        {
            if (File.Exists(GetEasyTierCoreExe()))
            {
                lblCoreStatus.Text = "● EasyTier " + EASYTIER_VERSION + " 免装 P2P 内核已就绪（国内低延迟 UDP 打洞）";
                lblCoreStatus.ForeColor = Color.FromArgb(110, 231, 183);
            }
            else
            {
                lblCoreStatus.Text = "○ 首次点击启动将自动下载 EasyTier " + EASYTIER_VERSION + " 免装内核（约 8MB，自动缓存）";
                lblCoreStatus.ForeColor = Color.FromArgb(251, 191, 36);
            }
        }

        private void BtnStartStopP2P_Click(object sender, EventArgs e)
        {
            if (isDownloadingCore) return;
            if (p2pRunning)
            {
                StopEasyTier();
                return;
            }

            if (!Program.IsAdministrator())
            {
                DialogResult dr = MessageBox.Show(
                    "创建免装虚拟局域网（WinTUN 网卡）需要管理员权限。\r\n\r\n是否立即以管理员身份重启极客联机？",
                    Program.APP_NAME, MessageBoxButtons.YesNo, MessageBoxIcon.Information);
                if (dr == DialogResult.Yes)
                {
                    SaveConfig();
                    Program.RestartAsAdmin();
                }
                return;
            }

            string room = txtRoomCode.Text.Trim();
            if (room.Length < 4)
            {
                MessageBox.Show("请输入至少 4 位房间号（建议 6 位数字）。", Program.APP_NAME, MessageBoxButtons.OK, MessageBoxIcon.Warning);
                return;
            }
            SaveConfig();

            if (!File.Exists(GetEasyTierCoreExe()))
            {
                DownloadAndStartEasyTier(room);
            }
            else
            {
                StartEasyTierProcess(room);
            }
        }

        private void DownloadAndStartEasyTier(string room)
        {
            // C# 5 compatible parameter capture via local copy
            StartDownloadCoreAsync(room);
        }

        private void StartDownloadCoreAsync(string room)
        {
            isDownloadingCore = true;
            btnStartStopP2P.Enabled = false;
            btnStartStopP2P.Text = "⏳ 正在自动下载 P2P 联机内核...";
            Log("首次使用：正在自动下载 EasyTier " + EASYTIER_VERSION + " 便携内核...");

            string targetRoom = room;
            ThreadPool.QueueUserWorkItem(delegate
            {
                string tmpZip = Path.Combine(appDataDir, "easytier_dl.zip");
                bool ok = false;
                string lastErr = "";

                for (int i = 0; i < EASYTIER_URLS.Length; i++)
                {
                    string url = EASYTIER_URLS[i];
                    try
                    {
                        UiLog("尝试下载源 " + (i + 1) + "：" + url);
                        using (WebClient wc = new WebClient())
                        {
                            wc.Headers.Add("User-Agent", "PocketLink/1.0");
                            wc.DownloadFile(url, tmpZip);
                        }
                        if (File.Exists(tmpZip) && new FileInfo(tmpZip).Length > 500000)
                        {
                            ok = true;
                            break;
                        }
                    }
                    catch (Exception ex)
                    {
                        lastErr = ex.Message;
                        UiLog("源 " + (i + 1) + " 失败：" + ex.Message);
                    }
                }

                if (ok)
                {
                    try
                    {
                        if (Directory.Exists(coreDir)) Directory.Delete(coreDir, true);
                        Directory.CreateDirectory(coreDir);
                        string extractTmp = Path.Combine(appDataDir, "extract_tmp");
                        if (Directory.Exists(extractTmp)) Directory.Delete(extractTmp, true);
                        ZipFile.ExtractToDirectory(tmpZip, extractTmp);

                        string[] allFiles = Directory.GetFiles(extractTmp, "*.*", SearchOption.AllDirectories);
                        for (int j = 0; j < allFiles.Length; j++)
                        {
                            string fn = Path.GetFileName(allFiles[j]);
                            File.Copy(allFiles[j], Path.Combine(coreDir, fn), true);
                        }
                        try { Directory.Delete(extractTmp, true); } catch { }
                        try { File.Delete(tmpZip); } catch { }
                    }
                    catch (Exception ex)
                    {
                        ok = false;
                        lastErr = "解压内核失败：" + ex.Message;
                    }
                }

                this.BeginInvoke((MethodInvoker)delegate
                {
                    isDownloadingCore = false;
                    btnStartStopP2P.Enabled = true;
                    RefreshCoreStatus();
                    if (ok && File.Exists(GetEasyTierCoreExe()))
                    {
                        Log("P2P 联机内核就绪，正在自动启动房间...");
                        StartEasyTierProcess(targetRoom);
                    }
                    else
                    {
                        UpdateModeAndRoleUi();
                        Log("下载内核失败：" + lastErr + "（可先切换顶部「同Wi-Fi / Radmin模式」立即联机）");
                        MessageBox.Show("自动下载 P2P 内核失败：" + lastErr + "\r\n\r\n你可以先切到顶部「同Wi-Fi / Radmin模式」直接联机，或检查网络后重试。",
                            Program.APP_NAME, MessageBoxButtons.OK, MessageBoxIcon.Warning);
                    }
                });
            });
        }

        private void StartEasyTierProcess(string room)
        {
            StopEasyTier();
            ResetPingStats();

            string safeRoom = Regex.Replace(room, "[^a-zA-Z0-9_-]", "");
            if (safeRoom.Length == 0) safeRoom = "100860";

            string peersArg;
            if (cmbRelayNode.SelectedIndex == 1)
                peersArg = "-p tcp://public.easytier.top:11010";
            else if (cmbRelayNode.SelectedIndex == 2)
                peersArg = "-p tcp://public2.easytier.cn:54321";
            else
                peersArg = "-p tcp://public.easytier.top:11010 -p tcp://public2.easytier.cn:54321";

            string ipArg = isHostRole ? ("-i " + HOST_VIRTUAL_IP) : "-d";
            string hostName = (isHostRole ? "Host-" : "Friend-") + Environment.MachineName;
            string args = "--network-name pocketlink_" + safeRoom
                + " --network-secret pksec_" + safeRoom
                + " " + ipArg
                + " --hostname \"" + hostName + "\""
                + " " + peersArg
                + " --latency-first --enable-kcp-proxy";

            try
            {
                ProcessStartInfo psi = new ProcessStartInfo();
                psi.FileName = GetEasyTierCoreExe();
                psi.Arguments = args;
                psi.WorkingDirectory = coreDir;
                psi.UseShellExecute = false;
                psi.CreateNoWindow = true;
                psi.RedirectStandardOutput = true;
                psi.RedirectStandardError = true;

                easyTierProc = new Process();
                easyTierProc.StartInfo = psi;
                easyTierProc.EnableRaisingEvents = true;
                easyTierProc.OutputDataReceived += delegate(object s, DataReceivedEventArgs ev)
                {
                    if (!string.IsNullOrEmpty(ev.Data) && (ev.Data.Contains("ERROR") || ev.Data.Contains("dhcp") || ev.Data.Contains("peer")))
                    {
                        UiLog("[P2P] " + ev.Data);
                    }
                };
                easyTierProc.Start();
                easyTierProc.BeginOutputReadLine();

                p2pRunning = true;
                activePeerIpToPing = isHostRole ? "" : HOST_VIRTUAL_IP;
                btnStartStopP2P.Text = "⏹ 断开并关闭房间（运行中）";
                btnStartStopP2P.NormalBg = Color.FromArgb(185, 28, 28);
                btnStartStopP2P.HoverBg = Color.FromArgb(220, 38, 38);
                btnStartStopP2P.Invalidate();

                if (isHostRole)
                {
                    AutoAllowFirewallSilent();
                    Log("房间 [" + safeRoom + "] 已创建！你的虚拟联机 IP 固定为 " + HOST_VIRTUAL_IP + "。把房间号发给朋友，开服时填 " + HOST_VIRTUAL_IP + " 即可。");
                    lblPingQuality.Text = "等待朋友加入房间...";
                }
                else
                {
                    Log("正在加入房间 [" + safeRoom + "]，自动连接房主 " + HOST_VIRTUAL_IP + "（优先 UDP P2P 低延迟直连）...");
                    lblPingQuality.Text = "正在打洞连接房主...";
                }
            }
            catch (Exception ex)
            {
                Log("启动 EasyTier 失败：" + ex.Message);
                StopEasyTier();
            }
        }

        private void StopEasyTier()
        {
            p2pRunning = false;
            if (activeMode == 0) activePeerIpToPing = "";
            try
            {
                if (easyTierProc != null && !easyTierProc.HasExited)
                {
                    easyTierProc.Kill();
                    easyTierProc.WaitForExit(1500);
                }
            }
            catch { }
            easyTierProc = null;

            // Ensure no leftover easytier-core started by us
            try
            {
                Process[] ps = Process.GetProcessesByName("easytier-core");
                for (int i = 0; i < ps.Length; i++)
                {
                    try { ps[i].Kill(); } catch { }
                }
            }
            catch { }

            lblRouteType.Text = "已断开";
            lblRouteType.ForeColor = Color.FromArgb(148, 163, 184);
            UpdateModeAndRoleUi();
        }

        private void ResetPingStats()
        {
            pingSentCount = 0;
            pingLostCount = 0;
            pingMinMs = 9999;
            pingMaxMs = 0;
            pingSumMs = 0;
            pingOkCount = 0;
            pingGraph.ClearSamples();
            lblPingValue.Text = "--";
            lblPingValue.ForeColor = Color.FromArgb(148, 163, 184);
            lblPingStats.Text = "最低 --ms  |  平均 --ms  |  丢包 0%";
        }

        private void MonitorTimer_Tick(object sender, EventArgs e)
        {
            if (monitorBusy) return;
            if (!p2pRunning && string.IsNullOrEmpty(activePeerIpToPing)) return;

            monitorBusy = true;
            bool runP2P = p2pRunning;
            bool hostRole = isHostRole;
            string targetIp = activePeerIpToPing;

            ThreadPool.QueueUserWorkItem(delegate
            {
                List<string> peerLines = new List<string>();
                string routeBadge = runP2P ? "P2P 组网中..." : "直连测速中";
                string discoveredPeerIp = targetIp;

                if (runP2P && File.Exists(GetEasyTierCliExe()))
                {
                    try
                    {
                        ProcessStartInfo psi = new ProcessStartInfo();
                        psi.FileName = GetEasyTierCliExe();
                        psi.Arguments = "peer";
                        psi.UseShellExecute = false;
                        psi.CreateNoWindow = true;
                        psi.RedirectStandardOutput = true;
                        psi.StandardOutputEncoding = Encoding.UTF8;
                        using (Process p = Process.Start(psi))
                        {
                            string output = p.StandardOutput.ReadToEnd();
                            p.WaitForExit(1200);
                            string[] lines = output.Split(new char[] { '\r', '\n' }, StringSplitOptions.RemoveEmptyEntries);
                            for (int i = 0; i < lines.Length; i++)
                            {
                                string ln = lines[i].Trim();
                                if (ln.Contains("10.126.126."))
                                {
                                    peerLines.Add(ln);
                                    Match m = Regex.Match(ln, @"10\.126\.126\.\d+");
                                    if (m.Success)
                                    {
                                        string pip = m.Value;
                                        if (hostRole && pip != HOST_VIRTUAL_IP && string.IsNullOrEmpty(discoveredPeerIp))
                                        {
                                            discoveredPeerIp = pip;
                                        }
                                        if (!hostRole && pip == HOST_VIRTUAL_IP)
                                        {
                                            if (ln.ToLowerInvariant().Contains("p2p")) routeBadge = "⚡ UDP P2P 直连";
                                            else if (ln.ToLowerInvariant().Contains("relay")) routeBadge = "🔀 节点中转";
                                        }
                                        else if (hostRole && pip != HOST_VIRTUAL_IP)
                                        {
                                            if (ln.ToLowerInvariant().Contains("p2p")) routeBadge = "⚡ UDP P2P 直连";
                                            else if (ln.ToLowerInvariant().Contains("relay")) routeBadge = "🔀 节点中转";
                                        }
                                    }
                                }
                            }
                        }
                    }
                    catch { }
                }

                int measuredMs = -1;
                if (!string.IsNullOrEmpty(discoveredPeerIp))
                {
                    try
                    {
                        using (Ping ping = new Ping())
                        {
                            PingReply rep = ping.Send(discoveredPeerIp, 850);
                            if (rep != null && rep.Status == IPStatus.Success)
                            {
                                measuredMs = (int)rep.RoundtripTime;
                                if (measuredMs <= 0) measuredMs = 1;
                            }
                        }
                    }
                    catch { }
                }

                this.BeginInvoke((MethodInvoker)delegate
                {
                    monitorBusy = false;
                    if (runP2P && !p2pRunning) return;

                    if (runP2P)
                    {
                        lstPeers.Items.Clear();
                        if (peerLines.Count == 0)
                        {
                            lstPeers.Items.Add(hostRole ? "等待朋友输入房间号加入..." : "正在连接房主 10.126.126.1...");
                        }
                        else
                        {
                            for (int i = 0; i < peerLines.Count; i++) lstPeers.Items.Add(peerLines[i]);
                        }
                        if (hostRole && !string.IsNullOrEmpty(discoveredPeerIp))
                        {
                            activePeerIpToPing = discoveredPeerIp;
                        }
                    }

                    lblRouteType.Text = routeBadge;
                    if (routeBadge.Contains("P2P")) lblRouteType.ForeColor = Color.FromArgb(16, 185, 129);
                    else if (routeBadge.Contains("中转")) lblRouteType.ForeColor = Color.FromArgb(245, 158, 11);
                    else lblRouteType.ForeColor = Color.FromArgb(96, 165, 250);

                    if (!string.IsNullOrEmpty(discoveredPeerIp))
                    {
                        pingSentCount++;
                        if (measuredMs >= 0)
                        {
                            pingOkCount++;
                            pingSumMs += measuredMs;
                            if (measuredMs < pingMinMs) pingMinMs = measuredMs;
                            if (measuredMs > pingMaxMs) pingMaxMs = measuredMs;

                            lblPingValue.Text = measuredMs.ToString();
                            if (measuredMs <= 40)
                            {
                                lblPingValue.ForeColor = Color.FromArgb(16, 185, 129);
                                lblPingQuality.Text = "● 极速流畅";
                                lblPingQuality.ForeColor = Color.FromArgb(16, 185, 129);
                            }
                            else if (measuredMs <= 90)
                            {
                                lblPingValue.ForeColor = Color.FromArgb(245, 158, 11);
                                lblPingQuality.Text = "● 联机正常";
                                lblPingQuality.ForeColor = Color.FromArgb(245, 158, 11);
                            }
                            else
                            {
                                lblPingValue.ForeColor = Color.FromArgb(239, 68, 68);
                                lblPingQuality.Text = "● 延迟偏高";
                                lblPingQuality.ForeColor = Color.FromArgb(239, 68, 68);
                            }
                            pingGraph.AddSample(measuredMs);
                        }
                        else
                        {
                            pingLostCount++;
                            lblPingValue.Text = "超时";
                            lblPingValue.ForeColor = Color.FromArgb(239, 68, 68);
                            lblPingQuality.Text = "● 等待对方响应";
                            lblPingQuality.ForeColor = Color.FromArgb(239, 68, 68);
                            pingGraph.AddSample(-1);
                        }

                        int avg = pingOkCount > 0 ? (int)(pingSumMs / pingOkCount) : 0;
                        int lossPct = pingSentCount > 0 ? (pingLostCount * 100 / pingSentCount) : 0;
                        string minStr = pingOkCount > 0 ? pingMinMs.ToString() : "--";
                        string avgStr = pingOkCount > 0 ? avg.ToString() : "--";
                        lblPingStats.Text = "目标 " + discoveredPeerIp + "  |  最低 " + minStr + "ms  |  平均 " + avgStr + "ms  |  丢包 " + lossPct + "%";
                    }
                });
            });
        }

        private void RefreshLocalIps()
        {
            cmbLocalIps.Items.Clear();
            List<string> radminList = new List<string>();
            List<string> lanList = new List<string>();
            List<string> otherList = new List<string>();

            try
            {
                NetworkInterface[] nics = NetworkInterface.GetAllNetworkInterfaces();
                for (int i = 0; i < nics.Length; i++)
                {
                    NetworkInterface nic = nics[i];
                    if (nic.OperationalStatus != OperationalStatus.Up) continue;
                    if (nic.NetworkInterfaceType == NetworkInterfaceType.Loopback) continue;
                    IPInterfaceProperties props = nic.GetIPProperties();
                    for (int j = 0; j < props.UnicastAddresses.Count; j++)
                    {
                        UnicastIPAddressInformation ua = props.UnicastAddresses[j];
                        if (ua.Address.AddressFamily != AddressFamily.InterNetwork) continue;
                        string ip = ua.Address.ToString();
                        string item = ip + "  (" + nic.Name + ")";
                        if (ip.StartsWith("26.")) radminList.Add("[Radmin] " + item);
                        else if (ip.StartsWith("192.168.")) lanList.Add("[局域网] " + item);
                        else if (ip.StartsWith("10.")) otherList.Add("[虚拟网] " + item);
                    }
                }
            }
            catch { }

            for (int i = 0; i < radminList.Count; i++) cmbLocalIps.Items.Add(radminList[i]);
            for (int i = 0; i < lanList.Count; i++) cmbLocalIps.Items.Add(lanList[i]);
            for (int i = 0; i < otherList.Count; i++) cmbLocalIps.Items.Add(otherList[i]);

            if (cmbLocalIps.Items.Count > 0) cmbLocalIps.SelectedIndex = 0;
            else cmbLocalIps.Items.Add("127.0.0.1 (未检测到活跃网卡)");
        }

        private string GetSelectedLocalIp()
        {
            if (cmbLocalIps.SelectedItem == null) return "";
            Match m = Regex.Match(cmbLocalIps.SelectedItem.ToString(), @"\d+\.\d+\.\d+\.\d+");
            return m.Success ? m.Value : "";
        }

        private void BtnLanPingToggle_Click(object sender, EventArgs e)
        {
            if (!string.IsNullOrEmpty(activePeerIpToPing) && !p2pRunning)
            {
                activePeerIpToPing = "";
                btnLanPingToggle.Text = "📡 开始实时监测对方延迟";
                btnLanPingToggle.NormalBg = Color.FromArgb(37, 99, 235);
                btnLanPingToggle.Invalidate();
                lblPingQuality.Text = "已停止监测";
                return;
            }
            string ip = txtFriendTargetIp.Text.Trim();
            if (!Regex.IsMatch(ip, @"^\d+\.\d+\.\d+\.\d+$"))
            {
                MessageBox.Show("请输入正确的 IPv4 地址（例如 26.x.x.x 或 192.168.x.x）。", Program.APP_NAME);
                return;
            }
            SaveConfig();
            ResetPingStats();
            activePeerIpToPing = ip;
            btnLanPingToggle.Text = "⏹ 停止延迟监测（监测中：" + ip + "）";
            btnLanPingToggle.NormalBg = Color.FromArgb(185, 28, 28);
            btnLanPingToggle.Invalidate();
            lstPeers.Items.Clear();
            lstPeers.Items.Add("直连测速目标：" + ip);
            Log("已开始每秒监测 " + ip + " 的实时延迟...");
        }

        private void BtnLanPortTest_Click(object sender, EventArgs e)
        {
            string ip = txtFriendTargetIp.Text.Trim();
            int port = 25565;
            if (!int.TryParse(txtTestPort.Text.Trim(), out port) || port <= 0 || port > 65535)
            {
                MessageBox.Show("请输入有效的端口号（1~65535）。", Program.APP_NAME);
                return;
            }
            Log("正在探测 " + ip + ":" + port + " TCP 连通性...");
            ThreadPool.QueueUserWorkItem(delegate
            {
                Stopwatch sw = Stopwatch.StartNew();
                bool ok = false;
                string err = "";
                try
                {
                    using (TcpClient tc = new TcpClient())
                    {
                        IAsyncResult ar = tc.BeginConnect(ip, port, null, null);
                        if (ar.AsyncWaitHandle.WaitOne(2000, false))
                        {
                            tc.EndConnect(ar);
                            ok = true;
                        }
                        else
                        {
                            err = "连接超时（2秒内无响应，请检查房主是否开服或防火墙是否放行）";
                        }
                    }
                }
                catch (Exception ex)
                {
                    err = ex.Message;
                }
                sw.Stop();
                UiLog(ok
                    ? ("✅ 端口畅通！" + ip + ":" + port + " 握手耗时 " + sw.ElapsedMilliseconds + " ms")
                    : ("❌ 端口不通 " + ip + ":" + port + "：" + err));
            });
        }

        private void AutoAllowFirewallSilent()
        {
            if (!Program.IsAdministrator()) return;
            ThreadPool.QueueUserWorkItem(delegate
            {
                try
                {
                    string cmd = "/c netsh advfirewall firewall show rule name=\"PocketLink_ICMP_In\" >nul 2>&1 || ("
                        + "netsh advfirewall firewall add rule name=\"PocketLink_ICMP_In\" dir=in action=allow protocol=icmpv4:8,any & "
                        + "netsh advfirewall firewall add rule name=\"PocketLink_Game_TCP\" dir=in action=allow protocol=TCP localport=1024-65535 & "
                        + "netsh advfirewall firewall add rule name=\"PocketLink_Game_UDP\" dir=in action=allow protocol=UDP localport=1024-65535)";
                    ProcessStartInfo psi = new ProcessStartInfo("cmd.exe", cmd);
                    psi.CreateNoWindow = true;
                    psi.UseShellExecute = false;
                    Process p = Process.Start(psi);
                    p.WaitForExit(3000);
                }
                catch { }
            });
        }

        private void BtnFirewallAllow_Click(object sender, EventArgs e)
        {
            if (!Program.IsAdministrator())
            {
                Program.RestartAsAdmin();
                return;
            }
            try
            {
                string cmd = "/c netsh advfirewall firewall add rule name=\"PocketLink_ICMP_In\" dir=in action=allow protocol=icmpv4:8,any & "
                    + "netsh advfirewall firewall add rule name=\"PocketLink_Game_TCP\" dir=in action=allow protocol=TCP localport=1024-65535 & "
                    + "netsh advfirewall firewall add rule name=\"PocketLink_Game_UDP\" dir=in action=allow protocol=UDP localport=1024-65535";
                ProcessStartInfo psi = new ProcessStartInfo("cmd.exe", cmd);
                psi.CreateNoWindow = true;
                psi.UseShellExecute = false;
                Process p = Process.Start(psi);
                p.WaitForExit(3000);
                Log("✅ 已一键放行 Windows 防火墙（Ping 测速 + 局域网游戏常用端口）！");
            }
            catch (Exception ex)
            {
                Log("放行防火墙失败：" + ex.Message);
            }
        }

        private void BtnBrowseGame_Click(object sender, EventArgs e)
        {
            using (FolderBrowserDialog fbd = new FolderBrowserDialog())
            {
                fbd.Description = "选择游戏根目录（例如火线精英单机文件夹、我的世界目录等）";
                if (Directory.Exists(txtGameDir.Text.Trim())) fbd.SelectedPath = txtGameDir.Text.Trim();
                if (fbd.ShowDialog() == DialogResult.OK)
                {
                    txtGameDir.Text = fbd.SelectedPath;
                    SaveConfig();
                    Log("已关联游戏目录：" + fbd.SelectedPath);
                }
            }
        }

        private void RunGameScript(string scriptName, bool runAsAdmin)
        {
            string dir = txtGameDir.Text.Trim();
            if (!Directory.Exists(dir))
            {
                MessageBox.Show("请先点击「选游戏目录」选择你的游戏文件夹。", Program.APP_NAME);
                return;
            }
            string full = Path.Combine(dir, scriptName);
            if (!File.Exists(full))
            {
                MessageBox.Show("目录中未找到 " + scriptName + "，请确认游戏目录是否正确。", Program.APP_NAME);
                return;
            }
            try
            {
                string curIp = (activeMode == 0) ? HOST_VIRTUAL_IP : GetSelectedLocalIp();
                if (scriptName == "启动联机服.bat" && curIp.Length > 0)
                {
                    Clipboard.SetText(curIp);
                    Log("已自动复制联机 IP [" + curIp + "] 到剪贴板，黑框弹出后直接右键粘贴回车即可！");
                }
                ProcessStartInfo psi = new ProcessStartInfo();
                psi.FileName = full;
                psi.WorkingDirectory = Path.GetDirectoryName(full);
                psi.UseShellExecute = true;
                if (runAsAdmin) psi.Verb = "runas";
                Process.Start(psi);
                Log("已启动：" + scriptName);
            }
            catch (Exception ex)
            {
                Log("启动 " + scriptName + " 失败：" + ex.Message);
            }
        }

        private void BtnLaunchGame_Click(object sender, EventArgs e)
        {
            string dir = txtGameDir.Text.Trim();
            if (!Directory.Exists(dir))
            {
                MessageBox.Show("请先选择游戏目录。", Program.APP_NAME);
                return;
            }
            string[] candidates = new string[]
            {
                Path.Combine(dir, "Client\\开始游戏.bat"),
                Path.Combine(dir, "开始游戏.bat")
            };
            for (int i = 0; i < candidates.Length; i++)
            {
                if (File.Exists(candidates[i]))
                {
                    string targetIp = (activeMode == 0) ? HOST_VIRTUAL_IP : (isHostRole ? GetSelectedLocalIp() : txtFriendTargetIp.Text.Trim());
                    if (targetIp.Length > 0) Clipboard.SetText(targetIp);
                    ProcessStartInfo psi = new ProcessStartInfo();
                    psi.FileName = candidates[i];
                    psi.WorkingDirectory = Path.GetDirectoryName(candidates[i]);
                    psi.UseShellExecute = true;
                    Process.Start(psi);
                    Log("已拉起游戏！服务器 IP [" + targetIp + "] 已复制到剪贴板，登录器里直接 Ctrl+V 粘贴。");
                    return;
                }
            }
            // Fallback: let user pick any exe/bat in the folder
            using (OpenFileDialog ofd = new OpenFileDialog())
            {
                ofd.InitialDirectory = dir;
                ofd.Filter = "游戏启动文件 (*.exe;*.bat)|*.exe;*.bat|所有文件 (*.*)|*.*";
                if (ofd.ShowDialog() == DialogResult.OK)
                {
                    ProcessStartInfo psi = new ProcessStartInfo(ofd.FileName);
                    psi.WorkingDirectory = Path.GetDirectoryName(ofd.FileName);
                    psi.UseShellExecute = true;
                    Process.Start(psi);
                    Log("已启动：" + Path.GetFileName(ofd.FileName));
                }
            }
        }

        private void LoadConfig()
        {
            string defaultGame = @"D:\火火线精英\火线单机(1)\火线精英单机v1.1\火线精英ai增强v1.1";
            if (Directory.Exists(defaultGame)) txtGameDir.Text = defaultGame;

            if (!File.Exists(configFile)) return;
            try
            {
                string[] lines = File.ReadAllLines(configFile, Encoding.UTF8);
                for (int i = 0; i < lines.Length; i++)
                {
                    int eq = lines[i].IndexOf('=');
                    if (eq <= 0) continue;
                    string k = lines[i].Substring(0, eq).Trim();
                    string v = lines[i].Substring(eq + 1).Trim();
                    if (k == "room" && v.Length >= 4) txtRoomCode.Text = v;
                    else if (k == "game_dir" && v.Length > 0) txtGameDir.Text = v;
                    else if (k == "friend_ip" && v.Length > 0) txtFriendTargetIp.Text = v;
                    else if (k == "role") isHostRole = (v != "friend");
                }
            }
            catch { }
        }

        private void SaveConfig()
        {
            try
            {
                StringBuilder sb = new StringBuilder();
                sb.AppendLine("room=" + txtRoomCode.Text.Trim());
                sb.AppendLine("game_dir=" + txtGameDir.Text.Trim());
                sb.AppendLine("friend_ip=" + txtFriendTargetIp.Text.Trim());
                sb.AppendLine("role=" + (isHostRole ? "host" : "friend"));
                File.WriteAllText(configFile, sb.ToString(), Encoding.UTF8);
            }
            catch { }
        }

        private void UiLog(string msg)
        {
            if (this.IsDisposed) return;
            try
            {
                this.BeginInvoke((MethodInvoker)delegate { Log(msg); });
            }
            catch { }
        }

        private void Log(string msg)
        {
            string line = "[" + DateTime.Now.ToString("HH:mm:ss") + "] " + msg + "\r\n";
            txtLog.AppendText(line);
        }

        private void MainForm_FormClosing(object sender, FormClosingEventArgs e)
        {
            SaveConfig();
            StopEasyTier();
        }
    }
}
