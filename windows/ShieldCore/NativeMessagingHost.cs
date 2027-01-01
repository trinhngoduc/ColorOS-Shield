using System.Buffers.Binary;
using System.Text;
using System.Text.Json;

namespace ColorOSShield.Core;

public static class NativeMessagingHost
{
    public static void RunStdioLoop()
    {
        using var stdin = Console.OpenStandardInput();
        using var stdout = Console.OpenStandardOutput();

        while (true)
        {
            var msg = ReadMessage(stdin);
            if (msg == null) break;

            string responseJson;
            try
            {
                var nowMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
                var state = BackupStore.LoadState();
                var response = new
                {
                    ok = true,
                    source = "windows_host",
                    blockingEnabled = state.BlockingEnabled,
                    nowMs,
                    groups = state.Groups
                };
                responseJson = JsonSerializer.Serialize(response, new JsonSerializerOptions
                {
                    PropertyNamingPolicy = JsonNamingPolicy.CamelCase
                });
            }
            catch (Exception ex)
            {
                responseJson = JsonSerializer.Serialize(new
                {
                    ok = false,
                    error = $"Không đọc được state.json: {ex.Message}"
                });
            }
            WriteMessage(stdout, responseJson);
        }
    }

    private static string? ReadMessage(Stream input)
    {
        Span<byte> lenBytes = stackalloc byte[4];
        if (!ReadExact(input, lenBytes)) return null;
        var length = BinaryPrimitives.ReadUInt32LittleEndian(lenBytes);
        if (length == 0 || length > 10 * 1024 * 1024) return null;

        var payload = new byte[length];
        if (!ReadExact(input, payload)) return null;
        return Encoding.UTF8.GetString(payload);
    }

    private static void WriteMessage(Stream output, string json)
    {
        var bytes = Encoding.UTF8.GetBytes(json);
        Span<byte> lenBytes = stackalloc byte[4];
        BinaryPrimitives.WriteUInt32LittleEndian(lenBytes, (uint)bytes.Length);
        output.Write(lenBytes);
        output.Write(bytes);
        output.Flush();
    }

    private static bool ReadExact(Stream stream, Span<byte> buffer)
    {
        var offset = 0;
        while (offset < buffer.Length)
        {
            var read = stream.Read(buffer[offset..]);
            if (read <= 0) return false;
            offset += read;
        }
        return true;
    }
}
