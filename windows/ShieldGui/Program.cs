using System;
using System.Threading;
using System.Windows.Forms;

namespace ColorOSShield.Gui;

internal static class Program
{
    public const string ActivateEventName = "ColorOSShieldGuiActivateEvent";

    [STAThread]
    private static void Main()
    {
        using var mutex = new Mutex(true, "ColorOSShieldGuiSingleInstance", out var createdNew);
        if (!createdNew)
        {
            // Bring the already-running window to the front silently (no popup MessageBox)
            try
            {
                using var evt = EventWaitHandle.OpenExisting(ActivateEventName);
                evt.Set();
            }
            catch
            {
                // Safe no-op if instance is shutting down
            }
            return;
        }

        Application.SetHighDpiMode(HighDpiMode.PerMonitorV2);
        ApplicationConfiguration.Initialize();
        Application.Run(new MainForm());
    }
}
