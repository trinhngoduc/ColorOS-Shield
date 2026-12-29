using System;
using System.Threading;
using System.Windows.Forms;

namespace ColorOSShield.Gui;

internal static class Program
{
    [STAThread]
    private static void Main()
    {
        using var mutex = new Mutex(true, "ColorOSShieldGuiSingleInstance", out var createdNew);
        if (!createdNew)
        {
            MessageBox.Show(
                "ColorOS Shield đang chạy ở khay hệ thống (System Tray).",
                "ColorOS Shield",
                MessageBoxButtons.OK,
                MessageBoxIcon.Information
            );
            return;
        }

        Application.SetHighDpiMode(HighDpiMode.PerMonitorV2);
        ApplicationConfiguration.Initialize();
        Application.Run(new MainForm());
    }
}
