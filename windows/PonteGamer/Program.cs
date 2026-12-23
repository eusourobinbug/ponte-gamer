using System.Diagnostics;
using System.Security.Principal;

namespace PonteGamer;

static class Program
{
    public static bool Simular;

    [STAThread]
    static int Main(string[] args)
    {
        Simular = args.Contains("--simular");
        bool bandeja = args.Contains("--bandeja");
        if (args.Contains("--autoteste")) return Autoteste.Rodar();
        if (args.Length == 3 && args[0] == "--qr-dump") return Autoteste.QrDump(args[1], args[2]);

        if (!Simular && !EhAdmin())
        {
            // Criar o adaptador do túnel exige administrador: reabre pedindo permissão (UAC).
            try
            {
                Process.Start(new ProcessStartInfo(Environment.ProcessPath, string.Join(' ', args)) { UseShellExecute = true, Verb = "runas" });
            }
            catch
            {
                MessageBox.Show("A Ponte Gamer precisa de permissão de administrador para criar o túnel.", "Ponte Gamer");
            }
            return 0;
        }

        using var unico = new Mutex(true, Simular ? "PonteGamer.Simulacao" : "Global\\PonteGamer", out bool primeiro);
        if (!primeiro)
        {
            AbrirNavegador($"http://127.0.0.1:{PainelWeb.PortaPadrao}/");
            return 0;
        }

        Application.EnableVisualStyles();
        Application.SetHighDpiMode(HighDpiMode.PerMonitorV2);

        var ponte = new Ponte();
        ponte.Iniciar();
        var painel = new PainelWeb(ponte);
        try { painel.Iniciar(Simular ? 0 : PainelWeb.PortaPadrao); }
        catch { painel.Iniciar(0); }
        Log.Info("Painel: " + painel.Url);
        if (Simular) File.WriteAllText(Path.Combine(Config.Pasta, "simulacao.txt"), $"{painel.Porta} {ponte.Pareamento.Porta}");

        using var icone = new NotifyIcon
        {
            Icon = Icone(),
            Text = "Ponte Gamer",
            Visible = true,
            ContextMenuStrip = new ContextMenuStrip(),
        };
        icone.ContextMenuStrip.Items.Add("Abrir painel", null, (_, _) => AbrirNavegador(painel.Url));
        icone.ContextMenuStrip.Items.Add("Parear celular", null, (_, _) => { ponte.Pareamento.Abrir(); AbrirNavegador(painel.Url); });
        icone.ContextMenuStrip.Items.Add(new ToolStripSeparator());
        icone.ContextMenuStrip.Items.Add("Encerrar a ponte", null, (_, _) => Application.Exit());
        icone.DoubleClick += (_, _) => AbrirNavegador(painel.Url);
        var ctx = new ApplicationContext();
        var oculto = new Form { ShowInTaskbar = false, WindowState = FormWindowState.Minimized, Opacity = 0 };
        oculto.Load += (_, _) => oculto.Hide();
        ctx.MainForm = oculto;
        painel.PedidoSair += () => oculto.BeginInvoke(new Action(Application.Exit));
        if (!bandeja && !args.Contains("--sem-navegador")) AbrirNavegador(painel.Url);
        if (ponte.ErroTunel != null && !Simular)
            icone.ShowBalloonTip(8000, "Ponte Gamer", "Não foi possível criar o túnel: " + ponte.ErroTunel, ToolTipIcon.Error);
        Application.Run(ctx);
        icone.Visible = false;
        ponte.Parar();
        Log.Info("Ponte Gamer encerrada");
        return 0;
    }

    static bool EhAdmin()
    {
        using var id = WindowsIdentity.GetCurrent();
        return new WindowsPrincipal(id).IsInRole(WindowsBuiltInRole.Administrator);
    }

    public static void AbrirNavegador(string url)
    {
        try { Process.Start(new ProcessStartInfo(url) { UseShellExecute = true }); } catch { }
    }

    static Icon Icone()
    {
        try { return Icon.ExtractAssociatedIcon(Environment.ProcessPath) ?? SystemIcons.Application; }
        catch { return SystemIcons.Application; }
    }
}
