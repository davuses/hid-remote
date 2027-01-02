using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading;
using System.Windows.Forms;
using Microsoft.Win32;

namespace HidRemoteReceiver
{
    internal static class Native
    {
        public const uint INPUT_MOUSE = 0;
        public const uint INPUT_KEYBOARD = 1;

        public const uint MOUSEEVENTF_MOVE = 0x0001;
        public const uint MOUSEEVENTF_LEFTDOWN = 0x0002;
        public const uint MOUSEEVENTF_LEFTUP = 0x0004;
        public const uint MOUSEEVENTF_RIGHTDOWN = 0x0008;
        public const uint MOUSEEVENTF_RIGHTUP = 0x0010;
        public const uint MOUSEEVENTF_MIDDLEDOWN = 0x0020;
        public const uint MOUSEEVENTF_MIDDLEUP = 0x0040;
        public const uint MOUSEEVENTF_XDOWN = 0x0080;
        public const uint MOUSEEVENTF_XUP = 0x0100;
        public const uint MOUSEEVENTF_WHEEL = 0x0800;
        public const uint MOUSEEVENTF_HWHEEL = 0x01000;

        public const uint XBUTTON1 = 0x0001;
        public const uint XBUTTON2 = 0x0002;

        public const uint KEYEVENTF_EXTENDEDKEY = 0x0001;
        public const uint KEYEVENTF_KEYUP = 0x0002;
        public const uint KEYEVENTF_UNICODE = 0x0004;
        public const uint KEYEVENTF_SCANCODE = 0x0008;

        public const int VK_CAPITAL = 0x14;
        public const ushort VK_PAUSE = 0x13;
        public const ushort VK_BROWSER_BACK = 0xA6;
        public const ushort VK_BROWSER_SEARCH = 0xAA;
        public const ushort VK_BROWSER_HOME = 0xAC;
        public const ushort VK_VOLUME_MUTE = 0xAD;
        public const ushort VK_VOLUME_DOWN = 0xAE;
        public const ushort VK_VOLUME_UP = 0xAF;
        public const ushort VK_MEDIA_NEXT_TRACK = 0xB0;
        public const ushort VK_MEDIA_PREV_TRACK = 0xB1;
        public const ushort VK_MEDIA_STOP = 0xB2;
        public const ushort VK_MEDIA_PLAY_PAUSE = 0xB3;
        public const ushort VK_APPS = 0x5D;

        [StructLayout(LayoutKind.Sequential)]
        public struct INPUT
        {
            public uint type;
            public InputUnion U;
        }

        [StructLayout(LayoutKind.Explicit)]
        public struct InputUnion
        {
            [FieldOffset(0)]
            public MOUSEINPUT mi;
            [FieldOffset(0)]
            public KEYBDINPUT ki;
            [FieldOffset(0)]
            public HARDWAREINPUT hi;
        }

        [StructLayout(LayoutKind.Sequential)]
        public struct MOUSEINPUT
        {
            public int dx;
            public int dy;
            public uint mouseData;
            public uint dwFlags;
            public uint time;
            public IntPtr dwExtraInfo;
        }

        [StructLayout(LayoutKind.Sequential)]
        public struct KEYBDINPUT
        {
            public ushort wVk;
            public ushort wScan;
            public uint dwFlags;
            public uint time;
            public IntPtr dwExtraInfo;
        }

        [StructLayout(LayoutKind.Sequential)]
        public struct HARDWAREINPUT
        {
            public uint uMsg;
            public ushort wParamL;
            public ushort wParamH;
        }

        [DllImport("user32.dll", SetLastError = true)]
        public static extern uint SendInput(uint nInputs, INPUT[] pInputs, int cbSize);

        [DllImport("user32.dll")]
        public static extern short GetKeyState(int nVirtKey);

        [DllImport("kernel32.dll")]
        public static extern bool AttachConsole(int dwProcessId);

        [DllImport("user32.dll", SetLastError = true)]
        public static extern bool DestroyIcon(IntPtr hIcon);
    }

    internal static class Protocol
    {
        public const byte MAGIC_0 = 0x48; // 'H'
        public const byte MAGIC_1 = 0x52; // 'R'
        public const byte VERSION = 0x01;

        public const byte TYPE_HID_REPORT = 0x01;
        public const byte TYPE_DISCOVER = 0x02;
        public const byte TYPE_DISCOVER_REPLY = 0x03;
        public const byte TYPE_PING = 0x04;
        public const byte TYPE_PONG = 0x05;
        public const byte TYPE_BYE = 0x06;
        public const byte TYPE_HIRES_SCROLL = 0x07;
        public const byte TYPE_UNICODE_TEXT = 0x08;
        public const byte TYPE_CLIPBOARD = 0x09;

        public const byte FLAG_CAPS_LOCK = 0x01;
        public const byte FLAG_HIRES_SCROLL = 0x02;
        public const byte FLAG_EXTENDED_TEXT = 0x04;
        public const byte FLAG_CLIPBOARD_PASTE = 0x01;
        public const int HEADER_SIZE = 4;
        public const int DEFAULT_PORT = 53535;

        public static bool HasValidHeader(byte[] data, int length, out byte type)
        {
            type = 0;
            if (data == null || length < HEADER_SIZE || data.Length < length)
            {
                return false;
            }
            if (data[0] != MAGIC_0 || data[1] != MAGIC_1 || data[2] != VERSION)
            {
                return false;
            }
            type = data[3];
            return true;
        }

        public static byte[] EncodeDiscover()
        {
            byte[] buf = new byte[HEADER_SIZE];
            buf[0] = MAGIC_0;
            buf[1] = MAGIC_1;
            buf[2] = VERSION;
            buf[3] = TYPE_DISCOVER;
            return buf;
        }

        public static byte[] EncodeDiscoverReply(int port, string name)
        {
            byte[] nameBytes = Encoding.UTF8.GetBytes(name ?? string.Empty);
            if (nameBytes.Length > 255)
            {
                byte[] trimmed = new byte[255];
                Buffer.BlockCopy(nameBytes, 0, trimmed, 0, 255);
                nameBytes = trimmed;
            }
            byte[] buf = new byte[HEADER_SIZE + 3 + nameBytes.Length];
            buf[0] = MAGIC_0;
            buf[1] = MAGIC_1;
            buf[2] = VERSION;
            buf[3] = TYPE_DISCOVER_REPLY;
            buf[4] = (byte)(port & 0xFF);
            buf[5] = (byte)((port >> 8) & 0xFF);
            buf[6] = (byte)nameBytes.Length;
            Buffer.BlockCopy(nameBytes, 0, buf, 7, nameBytes.Length);
            return buf;
        }

        public static byte[] EncodePing(int pingId)
        {
            byte[] buf = new byte[HEADER_SIZE + 2];
            buf[0] = MAGIC_0;
            buf[1] = MAGIC_1;
            buf[2] = VERSION;
            buf[3] = TYPE_PING;
            buf[4] = (byte)(pingId & 0xFF);
            buf[5] = (byte)((pingId >> 8) & 0xFF);
            return buf;
        }

        public static byte[] EncodePong(int pingId, bool capsLockOn)
        {
            byte[] buf = new byte[HEADER_SIZE + 3];
            buf[0] = MAGIC_0;
            buf[1] = MAGIC_1;
            buf[2] = VERSION;
            buf[3] = TYPE_PONG;
            buf[4] = (byte)(pingId & 0xFF);
            buf[5] = (byte)((pingId >> 8) & 0xFF);
            buf[6] = (byte)((capsLockOn ? FLAG_CAPS_LOCK : 0) | FLAG_HIRES_SCROLL | FLAG_EXTENDED_TEXT);
            return buf;
        }

        public static byte[] EncodeHiResScroll(int seq, short wheelDelta, short panDelta)
        {
            byte[] buf = new byte[HEADER_SIZE + 6];
            buf[0] = MAGIC_0;
            buf[1] = MAGIC_1;
            buf[2] = VERSION;
            buf[3] = TYPE_HIRES_SCROLL;
            buf[4] = (byte)(seq & 0xFF);
            buf[5] = (byte)((seq >> 8) & 0xFF);
            buf[6] = (byte)(wheelDelta & 0xFF);
            buf[7] = (byte)((wheelDelta >> 8) & 0xFF);
            buf[8] = (byte)(panDelta & 0xFF);
            buf[9] = (byte)((panDelta >> 8) & 0xFF);
            return buf;
        }

        public static byte[] EncodeUnicodeText(int seq, string text)
        {
            byte[] bytes = Encoding.UTF8.GetBytes(text ?? string.Empty);
            byte[] buf = new byte[HEADER_SIZE + 4 + bytes.Length];
            buf[0] = MAGIC_0;
            buf[1] = MAGIC_1;
            buf[2] = VERSION;
            buf[3] = TYPE_UNICODE_TEXT;
            buf[4] = (byte)(seq & 0xFF);
            buf[5] = (byte)((seq >> 8) & 0xFF);
            buf[6] = (byte)(bytes.Length & 0xFF);
            buf[7] = (byte)((bytes.Length >> 8) & 0xFF);
            if (bytes.Length > 0)
            {
                Buffer.BlockCopy(bytes, 0, buf, 8, bytes.Length);
            }
            return buf;
        }

        public static byte[] EncodeClipboard(int seq, string text, bool autoPaste)
        {
            byte[] bytes = Encoding.UTF8.GetBytes(text ?? string.Empty);
            byte[] buf = new byte[HEADER_SIZE + 5 + bytes.Length];
            buf[0] = MAGIC_0;
            buf[1] = MAGIC_1;
            buf[2] = VERSION;
            buf[3] = TYPE_CLIPBOARD;
            buf[4] = (byte)(seq & 0xFF);
            buf[5] = (byte)((seq >> 8) & 0xFF);
            buf[6] = autoPaste ? FLAG_CLIPBOARD_PASTE : (byte)0;
            buf[7] = (byte)(bytes.Length & 0xFF);
            buf[8] = (byte)((bytes.Length >> 8) & 0xFF);
            if (bytes.Length > 0)
            {
                Buffer.BlockCopy(bytes, 0, buf, 9, bytes.Length);
            }
            return buf;
        }

        public static byte[] EncodeHidReport(int seq, byte reportId, byte[] payload)
        {
            int payloadLen = payload != null ? payload.Length : 0;
            byte[] buf = new byte[HEADER_SIZE + 3 + payloadLen];
            buf[0] = MAGIC_0;
            buf[1] = MAGIC_1;
            buf[2] = VERSION;
            buf[3] = TYPE_HID_REPORT;
            buf[4] = (byte)(seq & 0xFF);
            buf[5] = (byte)((seq >> 8) & 0xFF);
            buf[6] = reportId;
            if (payloadLen > 0)
            {
                Buffer.BlockCopy(payload, 0, buf, 7, payloadLen);
            }
            return buf;
        }

        public static bool IsSeqNewer(int seq, bool hasPrev, int prevSeq)
        {
            if (!hasPrev)
            {
                return true;
            }
            int diff = (seq - prevSeq) & 0xFFFF;
            return diff > 0 && diff < 32768;
        }
    }

    internal struct ScanEntry
    {
        public ushort Scan;
        public bool Extended;
        public ushort VirtualKey; // used when Scan == 0 (e.g., Pause)

        public ScanEntry(ushort scan, bool extended)
        {
            Scan = scan;
            Extended = extended;
            VirtualKey = 0;
        }

        public static ScanEntry Vk(ushort vk)
        {
            ScanEntry e = new ScanEntry();
            e.Scan = 0;
            e.Extended = false;
            e.VirtualKey = vk;
            return e;
        }
    }

    internal sealed class InputState
    {
        private const byte REPORT_ID_MOUSE = 1;
        private const byte REPORT_ID_KEYBOARD = 2;
        private const byte REPORT_ID_CONSUMER = 3;
        private const int WHEEL_DELTA = 120;

        private readonly bool _inject;
        private readonly object _lock = new object();

        private bool _hasMouseSeq;
        private int _lastMouseSeq;
        private bool _hasKeySeq;
        private int _lastKeySeq;
        private bool _hasConsumerSeq;
        private int _lastConsumerSeq;
        private bool _hasHiResScrollSeq;
        private int _lastHiResScrollSeq;
        private bool _hasUnicodeSeq;
        private int _lastUnicodeSeq;
        private bool _hasClipboardSeq;
        private int _lastClipboardSeq;

        private int _buttons;
        private int _modifiers;
        private readonly HashSet<byte> _heldKeys = new HashSet<byte>();
        private int _heldConsumer;
        private int _lastHiResWheel;
        private int _lastHiResPan;
        private string _lastUnicodeText;
        private string _lastClipboardText;
        private bool _lastClipboardAutoPaste;

        private static readonly Dictionary<byte, ScanEntry> HidToScan = BuildScanMap();
        private static readonly ScanEntry[] ModifierScans = new ScanEntry[]
        {
            new ScanEntry(0x1D, false), // bit 0: Left Ctrl
            new ScanEntry(0x2A, false), // bit 1: Left Shift
            new ScanEntry(0x38, false), // bit 2: Left Alt
            new ScanEntry(0x5B, true),  // bit 3: Left GUI (Win)
            new ScanEntry(0x1D, true),  // bit 4: Right Ctrl
            new ScanEntry(0x36, false), // bit 5: Right Shift
            new ScanEntry(0x38, true),  // bit 6: Right Alt
            new ScanEntry(0x5C, true)   // bit 7: Right GUI
        };

        public int LastButtons { get { lock (_lock) { return _buttons; } } }
        public int LastModifiers { get { lock (_lock) { return _modifiers; } } }
        public int HeldKeyCount { get { lock (_lock) { return _heldKeys.Count; } } }
        public int LastConsumer { get { lock (_lock) { return _heldConsumer; } } }
        public int LastHiResWheel { get { lock (_lock) { return _lastHiResWheel; } } }
        public int LastHiResPan { get { lock (_lock) { return _lastHiResPan; } } }
        public string LastUnicodeText { get { lock (_lock) { return _lastUnicodeText; } } }
        public string LastClipboardText { get { lock (_lock) { return _lastClipboardText; } } }
        public bool LastClipboardAutoPaste { get { lock (_lock) { return _lastClipboardAutoPaste; } } }

        public InputState(bool inject)
        {
            _inject = inject;
        }

        public bool HasHeldInputs
        {
            get
            {
                lock (_lock)
                {
                    return _buttons != 0 || _modifiers != 0 || _heldKeys.Count > 0 || _heldConsumer != 0;
                }
            }
        }

        public void ResetSequences()
        {
            lock (_lock)
            {
                _hasMouseSeq = false;
                _hasKeySeq = false;
                _hasConsumerSeq = false;
                _hasHiResScrollSeq = false;
                _hasUnicodeSeq = false;
                _hasClipboardSeq = false;
            }
        }

        public void ProcessHiResScroll(int seq, int wheelDelta, int panDelta)
        {
            lock (_lock)
            {
                if (!Protocol.IsSeqNewer(seq, _hasHiResScrollSeq, _lastHiResScrollSeq))
                {
                    return;
                }
                _hasHiResScrollSeq = true;
                _lastHiResScrollSeq = seq;
                if (wheelDelta < -3600) wheelDelta = -3600;
                if (wheelDelta > 3600) wheelDelta = 3600;
                if (panDelta < -3600) panDelta = -3600;
                if (panDelta > 3600) panDelta = 3600;
                _lastHiResWheel = wheelDelta;
                _lastHiResPan = panDelta;

                List<Native.INPUT> inputs = new List<Native.INPUT>(2);
                if (wheelDelta != 0)
                {
                    inputs.Add(MakeMouse(0, 0, unchecked((uint)wheelDelta), Native.MOUSEEVENTF_WHEEL));
                }
                if (panDelta != 0)
                {
                    inputs.Add(MakeMouse(0, 0, unchecked((uint)panDelta), Native.MOUSEEVENTF_HWHEEL));
                }
                SendBatch(inputs);
            }
        }

        public void ProcessUnicodeText(int seq, string text)
        {
            lock (_lock)
            {
                if (!Protocol.IsSeqNewer(seq, _hasUnicodeSeq, _lastUnicodeSeq))
                {
                    return;
                }
                _hasUnicodeSeq = true;
                _lastUnicodeSeq = seq;
                _lastUnicodeText = text ?? string.Empty;
                if (string.IsNullOrEmpty(text))
                {
                    return;
                }

                List<Native.INPUT> inputs = new List<Native.INPUT>(64);
                for (int i = 0; i < text.Length; i++)
                {
                    char c = text[i];
                    if (c == '\r')
                    {
                        continue;
                    }
                    if (c == '\n')
                    {
                        AddScanEvent(inputs, new ScanEntry(0x1C, false), true);
                        AddScanEvent(inputs, new ScanEntry(0x1C, false), false);
                    }
                    else if (c == '\b')
                    {
                        AddScanEvent(inputs, new ScanEntry(0x0E, false), true);
                        AddScanEvent(inputs, new ScanEntry(0x0E, false), false);
                    }
                    else if (c == '\t')
                    {
                        AddScanEvent(inputs, new ScanEntry(0x0F, false), true);
                        AddScanEvent(inputs, new ScanEntry(0x0F, false), false);
                    }
                    else if (char.IsHighSurrogate(c) && i + 1 < text.Length && char.IsLowSurrogate(text[i + 1]))
                    {
                        char low = text[i + 1];
                        inputs.Add(MakeUnicode(c, true));
                        inputs.Add(MakeUnicode(low, true));
                        inputs.Add(MakeUnicode(c, false));
                        inputs.Add(MakeUnicode(low, false));
                        i++;
                    }
                    else
                    {
                        inputs.Add(MakeUnicode(c, true));
                        inputs.Add(MakeUnicode(c, false));
                    }

                    if (inputs.Count >= 60)
                    {
                        SendBatch(inputs);
                        inputs.Clear();
                    }
                }
                if (inputs.Count > 0)
                {
                    SendBatch(inputs);
                }
            }
        }

        public bool AcceptClipboardSeq(int seq, string text, bool autoPaste)
        {
            lock (_lock)
            {
                if (!Protocol.IsSeqNewer(seq, _hasClipboardSeq, _lastClipboardSeq))
                {
                    return false;
                }
                _hasClipboardSeq = true;
                _lastClipboardSeq = seq;
                _lastClipboardText = text ?? string.Empty;
                _lastClipboardAutoPaste = autoPaste;
                return true;
            }
        }

        public void SendCtrlV()
        {
            lock (_lock)
            {
                List<Native.INPUT> inputs = new List<Native.INPUT>(4);
                AddScanEvent(inputs, new ScanEntry(0x1D, false), true);  // Left Ctrl down
                AddScanEvent(inputs, new ScanEntry(0x2F, false), true);  // V down
                AddScanEvent(inputs, new ScanEntry(0x2F, false), false); // V up
                AddScanEvent(inputs, new ScanEntry(0x1D, false), false); // Left Ctrl up
                SendBatch(inputs);
            }
        }

        public void ProcessReport(int seq, byte reportId, byte[] payload, int offset, int length)
        {
            lock (_lock)
            {
                if (reportId == REPORT_ID_MOUSE && length >= 5)
                {
                    int buttons = payload[offset] & 0x1F;
                    int dx = (sbyte)payload[offset + 1];
                    int dy = (sbyte)payload[offset + 2];
                    int wheel = (sbyte)payload[offset + 3];
                    int pan = (sbyte)payload[offset + 4];
                    ApplyMouse(seq, buttons, dx, dy, wheel, pan);
                }
                else if (reportId == REPORT_ID_KEYBOARD && length >= 8)
                {
                    if (!Protocol.IsSeqNewer(seq, _hasKeySeq, _lastKeySeq))
                    {
                        return;
                    }
                    _hasKeySeq = true;
                    _lastKeySeq = seq;
                    int mods = payload[offset] & 0xFF;
                    HashSet<byte> nextKeys = new HashSet<byte>();
                    for (int i = 2; i < 8; i++)
                    {
                        byte k = payload[offset + i];
                        if (k != 0)
                        {
                            nextKeys.Add(k);
                        }
                    }
                    ApplyKeyboard(mods, nextKeys);
                }
                else if (reportId == REPORT_ID_CONSUMER && length >= 2)
                {
                    if (!Protocol.IsSeqNewer(seq, _hasConsumerSeq, _lastConsumerSeq))
                    {
                        return;
                    }
                    _hasConsumerSeq = true;
                    _lastConsumerSeq = seq;
                    int usage = (payload[offset] & 0xFF) | ((payload[offset + 1] & 0xFF) << 8);
                    ApplyConsumer(usage);
                }
            }
        }

        private void ApplyMouse(int seq, int nextButtons, int dx, int dy, int wheel, int pan)
        {
            List<Native.INPUT> inputs = new List<Native.INPUT>(8);

            if (dx != 0 || dy != 0)
            {
                inputs.Add(MakeMouse(dx, dy, 0, Native.MOUSEEVENTF_MOVE));
            }
            if (wheel != 0)
            {
                inputs.Add(MakeMouse(0, 0, unchecked((uint)(wheel * WHEEL_DELTA)), Native.MOUSEEVENTF_WHEEL));
            }
            if (pan != 0)
            {
                inputs.Add(MakeMouse(0, 0, unchecked((uint)(pan * WHEEL_DELTA)), Native.MOUSEEVENTF_HWHEEL));
            }

            if (Protocol.IsSeqNewer(seq, _hasMouseSeq, _lastMouseSeq))
            {
                _hasMouseSeq = true;
                _lastMouseSeq = seq;
                int changed = _buttons ^ nextButtons;
                if (changed != 0)
                {
                    AddButtonDiff(inputs, changed, nextButtons, 0x01, Native.MOUSEEVENTF_LEFTDOWN, Native.MOUSEEVENTF_LEFTUP, 0);
                    AddButtonDiff(inputs, changed, nextButtons, 0x02, Native.MOUSEEVENTF_RIGHTDOWN, Native.MOUSEEVENTF_RIGHTUP, 0);
                    AddButtonDiff(inputs, changed, nextButtons, 0x04, Native.MOUSEEVENTF_MIDDLEDOWN, Native.MOUSEEVENTF_MIDDLEUP, 0);
                    AddButtonDiff(inputs, changed, nextButtons, 0x08, Native.MOUSEEVENTF_XDOWN, Native.MOUSEEVENTF_XUP, Native.XBUTTON1);
                    AddButtonDiff(inputs, changed, nextButtons, 0x10, Native.MOUSEEVENTF_XDOWN, Native.MOUSEEVENTF_XUP, Native.XBUTTON2);
                    _buttons = nextButtons;
                }
            }

            SendBatch(inputs);
        }

        private static void AddButtonDiff(List<Native.INPUT> inputs, int changed, int nextButtons, int mask, uint downFlag, uint upFlag, uint mouseData)
        {
            if ((changed & mask) == 0)
            {
                return;
            }
            bool down = (nextButtons & mask) != 0;
            inputs.Add(MakeMouse(0, 0, mouseData, down ? downFlag : upFlag));
        }

        private void ApplyKeyboard(int nextMods, HashSet<byte> nextKeys)
        {
            List<Native.INPUT> inputs = new List<Native.INPUT>(16);

            // Release removed keys first.
            foreach (byte k in _heldKeys)
            {
                if (!nextKeys.Contains(k))
                {
                    AddHidKeyEvent(inputs, k, false);
                }
            }

            // Update modifiers before pressing new keys.
            int modChanged = _modifiers ^ nextMods;
            for (int bit = 0; bit < 8; bit++)
            {
                int mask = 1 << bit;
                if ((modChanged & mask) != 0)
                {
                    bool down = (nextMods & mask) != 0;
                    AddScanEvent(inputs, ModifierScans[bit], down);
                }
            }

            // Press newly added keys.
            foreach (byte k in nextKeys)
            {
                if (!_heldKeys.Contains(k))
                {
                    AddHidKeyEvent(inputs, k, true);
                }
            }

            _modifiers = nextMods;
            _heldKeys.Clear();
            foreach (byte k in nextKeys)
            {
                _heldKeys.Add(k);
            }

            SendBatch(inputs);
        }

        private void ApplyConsumer(int usage)
        {
            if (usage == _heldConsumer)
            {
                return;
            }
            List<Native.INPUT> inputs = new List<Native.INPUT>(2);
            if (_heldConsumer != 0)
            {
                ushort prevVk = MapConsumerUsage(_heldConsumer);
                if (prevVk != 0)
                {
                    inputs.Add(MakeVk(prevVk, false));
                }
            }
            if (usage != 0)
            {
                ushort nextVk = MapConsumerUsage(usage);
                if (nextVk != 0)
                {
                    inputs.Add(MakeVk(nextVk, true));
                }
            }
            _heldConsumer = usage;
            SendBatch(inputs);
        }

        public void ReleaseAll()
        {
            lock (_lock)
            {
                List<Native.INPUT> inputs = new List<Native.INPUT>(16);
                if (_buttons != 0)
                {
                    AddButtonDiff(inputs, _buttons, 0, 0x01, Native.MOUSEEVENTF_LEFTDOWN, Native.MOUSEEVENTF_LEFTUP, 0);
                    AddButtonDiff(inputs, _buttons, 0, 0x02, Native.MOUSEEVENTF_RIGHTDOWN, Native.MOUSEEVENTF_RIGHTUP, 0);
                    AddButtonDiff(inputs, _buttons, 0, 0x04, Native.MOUSEEVENTF_MIDDLEDOWN, Native.MOUSEEVENTF_MIDDLEUP, 0);
                    AddButtonDiff(inputs, _buttons, 0, 0x08, Native.MOUSEEVENTF_XDOWN, Native.MOUSEEVENTF_XUP, Native.XBUTTON1);
                    AddButtonDiff(inputs, _buttons, 0, 0x10, Native.MOUSEEVENTF_XDOWN, Native.MOUSEEVENTF_XUP, Native.XBUTTON2);
                    _buttons = 0;
                }
                foreach (byte k in _heldKeys)
                {
                    AddHidKeyEvent(inputs, k, false);
                }
                _heldKeys.Clear();
                if (_modifiers != 0)
                {
                    for (int bit = 0; bit < 8; bit++)
                    {
                        if ((_modifiers & (1 << bit)) != 0)
                        {
                            AddScanEvent(inputs, ModifierScans[bit], false);
                        }
                    }
                    _modifiers = 0;
                }
                if (_heldConsumer != 0)
                {
                    ushort vk = MapConsumerUsage(_heldConsumer);
                    if (vk != 0)
                    {
                        inputs.Add(MakeVk(vk, false));
                    }
                    _heldConsumer = 0;
                }
                _hasMouseSeq = false;
                _hasKeySeq = false;
                _hasConsumerSeq = false;
                _hasHiResScrollSeq = false;
                _hasUnicodeSeq = false;
                _hasClipboardSeq = false;
                SendBatch(inputs);
            }
        }

        private void SendBatch(List<Native.INPUT> inputs)
        {
            if (!_inject || inputs.Count == 0)
            {
                return;
            }
            Native.INPUT[] arr = inputs.ToArray();
            Native.SendInput((uint)arr.Length, arr, Marshal.SizeOf(typeof(Native.INPUT)));
        }

        private static Native.INPUT MakeMouse(int dx, int dy, uint mouseData, uint flags)
        {
            Native.INPUT input = new Native.INPUT();
            input.type = Native.INPUT_MOUSE;
            input.U.mi.dx = dx;
            input.U.mi.dy = dy;
            input.U.mi.mouseData = mouseData;
            input.U.mi.dwFlags = flags;
            input.U.mi.time = 0;
            input.U.mi.dwExtraInfo = IntPtr.Zero;
            return input;
        }

        private static void AddHidKeyEvent(List<Native.INPUT> inputs, byte hidCode, bool down)
        {
            ScanEntry entry;
            if (!HidToScan.TryGetValue(hidCode, out entry))
            {
                return;
            }
            AddScanEvent(inputs, entry, down);
        }

        private static void AddScanEvent(List<Native.INPUT> inputs, ScanEntry entry, bool down)
        {
            if (entry.VirtualKey != 0)
            {
                inputs.Add(MakeVk(entry.VirtualKey, down));
                return;
            }
            Native.INPUT input = new Native.INPUT();
            input.type = Native.INPUT_KEYBOARD;
            input.U.ki.wVk = 0;
            input.U.ki.wScan = entry.Scan;
            uint flags = Native.KEYEVENTF_SCANCODE;
            if (entry.Extended)
            {
                flags |= Native.KEYEVENTF_EXTENDEDKEY;
            }
            if (!down)
            {
                flags |= Native.KEYEVENTF_KEYUP;
            }
            input.U.ki.dwFlags = flags;
            input.U.ki.time = 0;
            input.U.ki.dwExtraInfo = IntPtr.Zero;
            inputs.Add(input);
        }

        private static Native.INPUT MakeVk(ushort vk, bool down)
        {
            Native.INPUT input = new Native.INPUT();
            input.type = Native.INPUT_KEYBOARD;
            input.U.ki.wVk = vk;
            input.U.ki.wScan = 0;
            input.U.ki.dwFlags = down ? 0u : Native.KEYEVENTF_KEYUP;
            input.U.ki.time = 0;
            input.U.ki.dwExtraInfo = IntPtr.Zero;
            return input;
        }

        private static Native.INPUT MakeUnicode(char c, bool down)
        {
            Native.INPUT input = new Native.INPUT();
            input.type = Native.INPUT_KEYBOARD;
            input.U.ki.wVk = 0;
            input.U.ki.wScan = (ushort)c;
            input.U.ki.dwFlags = down ? Native.KEYEVENTF_UNICODE : (Native.KEYEVENTF_UNICODE | Native.KEYEVENTF_KEYUP);
            input.U.ki.time = 0;
            input.U.ki.dwExtraInfo = IntPtr.Zero;
            return input;
        }

        public static ushort MapConsumerUsage(int usage)
        {
            switch (usage)
            {
                case 0x040: return Native.VK_APPS;
                case 0x0B5: return Native.VK_MEDIA_NEXT_TRACK;
                case 0x0B6: return Native.VK_MEDIA_PREV_TRACK;
                case 0x0B7: return Native.VK_MEDIA_STOP;
                case 0x0CD: return Native.VK_MEDIA_PLAY_PAUSE;
                case 0x0E2: return Native.VK_VOLUME_MUTE;
                case 0x0E9: return Native.VK_VOLUME_UP;
                case 0x0EA: return Native.VK_VOLUME_DOWN;
                case 0x221: return Native.VK_BROWSER_SEARCH;
                case 0x223: return Native.VK_BROWSER_HOME;
                case 0x224: return Native.VK_BROWSER_BACK;
                default: return 0;
            }
        }

        private static Dictionary<byte, ScanEntry> BuildScanMap()
        {
            Dictionary<byte, ScanEntry> m = new Dictionary<byte, ScanEntry>();
            // Letters A-Z (0x04..0x1D)
            m[0x04] = new ScanEntry(0x1E, false); // A
            m[0x05] = new ScanEntry(0x30, false); // B
            m[0x06] = new ScanEntry(0x2E, false); // C
            m[0x07] = new ScanEntry(0x20, false); // D
            m[0x08] = new ScanEntry(0x12, false); // E
            m[0x09] = new ScanEntry(0x21, false); // F
            m[0x0A] = new ScanEntry(0x22, false); // G
            m[0x0B] = new ScanEntry(0x23, false); // H
            m[0x0C] = new ScanEntry(0x17, false); // I
            m[0x0D] = new ScanEntry(0x24, false); // J
            m[0x0E] = new ScanEntry(0x25, false); // K
            m[0x0F] = new ScanEntry(0x26, false); // L
            m[0x10] = new ScanEntry(0x32, false); // M
            m[0x11] = new ScanEntry(0x31, false); // N
            m[0x12] = new ScanEntry(0x18, false); // O
            m[0x13] = new ScanEntry(0x19, false); // P
            m[0x14] = new ScanEntry(0x10, false); // Q
            m[0x15] = new ScanEntry(0x13, false); // R
            m[0x16] = new ScanEntry(0x1F, false); // S
            m[0x17] = new ScanEntry(0x14, false); // T
            m[0x18] = new ScanEntry(0x16, false); // U
            m[0x19] = new ScanEntry(0x2F, false); // V
            m[0x1A] = new ScanEntry(0x11, false); // W
            m[0x1B] = new ScanEntry(0x2D, false); // X
            m[0x1C] = new ScanEntry(0x15, false); // Y
            m[0x1D] = new ScanEntry(0x2C, false); // Z

            // Numbers 1..0 (0x1E..0x27)
            for (int i = 0; i < 10; i++)
            {
                m[(byte)(0x1E + i)] = new ScanEntry((ushort)(0x02 + i), false);
            }

            // Control & punctuation
            m[0x28] = new ScanEntry(0x1C, false); // Enter
            m[0x29] = new ScanEntry(0x01, false); // Escape
            m[0x2A] = new ScanEntry(0x0E, false); // Backspace
            m[0x2B] = new ScanEntry(0x0F, false); // Tab
            m[0x2C] = new ScanEntry(0x39, false); // Space
            m[0x2D] = new ScanEntry(0x0C, false); // Minus
            m[0x2E] = new ScanEntry(0x0D, false); // Equal
            m[0x2F] = new ScanEntry(0x1A, false); // Left brace
            m[0x30] = new ScanEntry(0x1B, false); // Right brace
            m[0x31] = new ScanEntry(0x2B, false); // Backslash
            m[0x32] = new ScanEntry(0x2B, false); // Non-US #
            m[0x33] = new ScanEntry(0x27, false); // Semicolon
            m[0x34] = new ScanEntry(0x28, false); // Apostrophe
            m[0x35] = new ScanEntry(0x29, false); // Grave
            m[0x36] = new ScanEntry(0x33, false); // Comma
            m[0x37] = new ScanEntry(0x34, false); // Dot
            m[0x38] = new ScanEntry(0x35, false); // Slash
            m[0x39] = new ScanEntry(0x3A, false); // Caps Lock

            // Function keys F1..F12
            for (int i = 0; i < 10; i++)
            {
                m[(byte)(0x3A + i)] = new ScanEntry((ushort)(0x3B + i), false);
            }
            m[0x44] = new ScanEntry(0x57, false); // F11
            m[0x45] = new ScanEntry(0x58, false); // F12

            // Navigation & editing
            m[0x46] = new ScanEntry(0x37, true);  // Print Screen
            m[0x47] = new ScanEntry(0x46, false); // Scroll Lock
            m[0x48] = ScanEntry.Vk(Native.VK_PAUSE); // Pause
            m[0x49] = new ScanEntry(0x52, true);  // Insert
            m[0x4A] = new ScanEntry(0x47, true);  // Home
            m[0x4B] = new ScanEntry(0x49, true);  // Page Up
            m[0x4C] = new ScanEntry(0x53, true);  // Delete
            m[0x4D] = new ScanEntry(0x4F, true);  // End
            m[0x4E] = new ScanEntry(0x51, true);  // Page Down
            m[0x4F] = new ScanEntry(0x4D, true);  // Right
            m[0x50] = new ScanEntry(0x4B, true);  // Left
            m[0x51] = new ScanEntry(0x50, true);  // Down
            m[0x52] = new ScanEntry(0x48, true);  // Up
            m[0x65] = new ScanEntry(0x5D, true);  // Context Menu / Application
            return m;
        }
    }

    internal sealed class UdpServer : IDisposable
    {
        private readonly int _requestedPort;
        private readonly InputState _input;
        private readonly Action<string> _onClientChanged;
        private readonly Action<string, bool> _onClipboard;
        private UdpClient _udp;
        private Thread _thread;
        private volatile bool _running;
        private string _clientIp;
        private string _clientEndpoint;
        private long _lastPacketTicks;
        private readonly object _stateLock = new object();

        public int BoundPort { get; private set; }
        public string ConnectedClientIp { get { lock (_stateLock) { return _clientIp; } } }
        public InputState Input { get { return _input; } }

        public UdpServer(int port, bool injectInput, Action<string> onClientChanged)
            : this(port, injectInput, onClientChanged, null)
        {
        }

        public UdpServer(int port, bool injectInput, Action<string> onClientChanged, Action<string, bool> onClipboard)
        {
            _requestedPort = port;
            _input = new InputState(injectInput);
            _onClientChanged = onClientChanged;
            _onClipboard = onClipboard;
        }

        public void Start()
        {
            _udp = new UdpClient(new IPEndPoint(IPAddress.Any, _requestedPort));
            _udp.Client.ReceiveBufferSize = 1024 * 256;
            BoundPort = ((IPEndPoint)_udp.Client.LocalEndPoint).Port;
            _running = true;
            _thread = new Thread(ReceiveLoop);
            _thread.IsBackground = true;
            _thread.Priority = ThreadPriority.AboveNormal;
            _thread.Name = "HidRemoteUdpRx";
            _thread.Start();
        }

        public void CheckWatchdog()
        {
            bool stale = false;
            lock (_stateLock)
            {
                if (_clientIp != null)
                {
                    long elapsedMs = (DateTime.UtcNow.Ticks - Interlocked.Read(ref _lastPacketTicks)) / TimeSpan.TicksPerMillisecond;
                    if (elapsedMs > 15000)
                    {
                        stale = true;
                        _clientIp = null;
                        _clientEndpoint = null;
                    }
                }
            }
            if (stale)
            {
                _input.ReleaseAll();
                NotifyClient(null);
            }
        }

        private void ReceiveLoop()
        {
            IPEndPoint remote = new IPEndPoint(IPAddress.Any, 0);
            while (_running)
            {
                byte[] data;
                try
                {
                    data = _udp.Receive(ref remote);
                }
                catch (SocketException)
                {
                    if (!_running) break;
                    continue;
                }
                catch (ObjectDisposedException)
                {
                    break;
                }

                byte type;
                if (!Protocol.HasValidHeader(data, data.Length, out type))
                {
                    continue;
                }

                if (type == Protocol.TYPE_DISCOVER)
                {
                    byte[] reply = Protocol.EncodeDiscoverReply(BoundPort, Environment.MachineName);
                    TrySend(reply, remote);
                    continue;
                }

                if (type == Protocol.TYPE_PING)
                {
                    if (data.Length < 6) continue;
                    int pingId = (data[4] & 0xFF) | ((data[5] & 0xFF) << 8);
                    bool caps = (Native.GetKeyState(Native.VK_CAPITAL) & 1) != 0;
                    TrackClient(remote);
                    byte[] pong = Protocol.EncodePong(pingId, caps);
                    TrySend(pong, remote);
                    continue;
                }

                if (type == Protocol.TYPE_BYE)
                {
                    _input.ReleaseAll();
                    SetClient(null, null);
                    continue;
                }

                if (type == Protocol.TYPE_HID_REPORT)
                {
                    if (data.Length < 7) continue;
                    TrackClient(remote);
                    int seq = (data[4] & 0xFF) | ((data[5] & 0xFF) << 8);
                    byte reportId = data[6];
                    _input.ProcessReport(seq, reportId, data, 7, data.Length - 7);
                    continue;
                }

                if (type == Protocol.TYPE_HIRES_SCROLL)
                {
                    if (data.Length < 10) continue;
                    TrackClient(remote);
                    int seq = (data[4] & 0xFF) | ((data[5] & 0xFF) << 8);
                    int wheelDelta = (short)((data[6] & 0xFF) | ((data[7] & 0xFF) << 8));
                    int panDelta = (short)((data[8] & 0xFF) | ((data[9] & 0xFF) << 8));
                    _input.ProcessHiResScroll(seq, wheelDelta, panDelta);
                    continue;
                }

                if (type == Protocol.TYPE_UNICODE_TEXT)
                {
                    if (data.Length < 8) continue;
                    TrackClient(remote);
                    int seq = (data[4] & 0xFF) | ((data[5] & 0xFF) << 8);
                    int byteLen = (data[6] & 0xFF) | ((data[7] & 0xFF) << 8);
                    if (data.Length < 8 + byteLen) continue;
                    string text = Encoding.UTF8.GetString(data, 8, byteLen);
                    _input.ProcessUnicodeText(seq, text);
                    continue;
                }

                if (type == Protocol.TYPE_CLIPBOARD)
                {
                    if (data.Length < 9) continue;
                    TrackClient(remote);
                    int seq = (data[4] & 0xFF) | ((data[5] & 0xFF) << 8);
                    bool autoPaste = (data[6] & Protocol.FLAG_CLIPBOARD_PASTE) != 0;
                    int byteLen = (data[7] & 0xFF) | ((data[8] & 0xFF) << 8);
                    if (data.Length < 9 + byteLen) continue;
                    string text = Encoding.UTF8.GetString(data, 9, byteLen);
                    if (_input.AcceptClipboardSeq(seq, text, autoPaste) && _onClipboard != null)
                    {
                        try
                        {
                            _onClipboard(text, autoPaste);
                        }
                        catch
                        {
                        }
                    }
                    continue;
                }
            }
        }

        private void TrackClient(IPEndPoint remote)
        {
            string ip = remote.Address.ToString();
            string endpoint = remote.ToString();
            bool endpointChanged = false;
            bool ipChanged = false;
            lock (_stateLock)
            {
                Interlocked.Exchange(ref _lastPacketTicks, DateTime.UtcNow.Ticks);
                if (_clientEndpoint != endpoint)
                {
                    endpointChanged = (_clientEndpoint != null);
                    _clientEndpoint = endpoint;
                }
                if (_clientIp != ip)
                {
                    _clientIp = ip;
                    ipChanged = true;
                }
            }
            if (endpointChanged)
            {
                _input.ReleaseAll();
            }
            if (ipChanged)
            {
                NotifyClient(ip);
            }
        }

        private void SetClient(string ip, string endpoint)
        {
            bool changed = false;
            lock (_stateLock)
            {
                _clientEndpoint = endpoint;
                if (_clientIp != ip)
                {
                    _clientIp = ip;
                    changed = true;
                }
            }
            if (changed)
            {
                NotifyClient(ip);
            }
        }

        private void NotifyClient(string ip)
        {
            if (_onClientChanged != null)
            {
                try
                {
                    _onClientChanged(ip);
                }
                catch
                {
                }
            }
        }

        private void TrySend(byte[] data, IPEndPoint remote)
        {
            try
            {
                _udp.Send(data, data.Length, remote);
            }
            catch
            {
            }
        }

        public void Dispose()
        {
            _running = false;
            _input.ReleaseAll();
            if (_udp != null)
            {
                try
                {
                    _udp.Close();
                }
                catch
                {
                }
                _udp = null;
            }
            if (_thread != null && _thread.IsAlive)
            {
                _thread.Join(500);
            }
        }
    }

    internal sealed class TrayAppContext : ApplicationContext
    {
        private const string RunKeyPath = "Software\\Microsoft\\Windows\\CurrentVersion\\Run";
        private const string RunValueName = "HidRemoteReceiver";

        private readonly int _port;
        private readonly UdpServer _server;
        private readonly NotifyIcon _tray;
        private readonly Icon _icon;
        private readonly ToolStripMenuItem _statusItem;
        private readonly ToolStripMenuItem _clientItem;
        private readonly ToolStripMenuItem _startupItem;
        private readonly System.Windows.Forms.Timer _watchdog;
        private readonly SynchronizationContext _uiContext;

        public TrayAppContext(int port)
        {
            _port = port;
            _uiContext = SynchronizationContext.Current;
            _icon = CreateTrayIcon();
            _server = new UdpServer(port, true, OnClientChanged, OnClipboardReceived);

            ContextMenuStrip menu = new ContextMenuStrip();
            string ip = GetPrimaryLanIp();
            _statusItem = new ToolStripMenuItem(string.Format("{0}  ({1}:{2})", Environment.MachineName, ip, port));
            _statusItem.Enabled = false;
            _clientItem = new ToolStripMenuItem("Phone: waiting for connection");
            _clientItem.Enabled = false;

            ToolStripMenuItem copyIpItem = new ToolStripMenuItem("Copy IP address", null, OnCopyIp);
            ToolStripMenuItem fwItem = new ToolStripMenuItem(string.Format("Allow UDP {0} in Windows Firewall", port), null, OnAllowFirewall);
            _startupItem = new ToolStripMenuItem("Start with Windows", null, OnToggleStartup);
            _startupItem.Checked = IsStartupEnabled();
            ToolStripMenuItem exitItem = new ToolStripMenuItem("Exit", null, OnExit);

            menu.Items.Add(_statusItem);
            menu.Items.Add(_clientItem);
            menu.Items.Add(new ToolStripSeparator());
            menu.Items.Add(copyIpItem);
            menu.Items.Add(fwItem);
            menu.Items.Add(_startupItem);
            menu.Items.Add(new ToolStripSeparator());
            menu.Items.Add(exitItem);

            _tray = new NotifyIcon();
            _tray.Icon = _icon;
            _tray.ContextMenuStrip = menu;
            _tray.Text = TruncateTooltip(string.Format("HID Remote · {0}:{1}", ip, port));
            _tray.Visible = true;
            _tray.DoubleClick += OnCopyIp;

            _server.Start();

            _watchdog = new System.Windows.Forms.Timer();
            _watchdog.Interval = 5000;
            _watchdog.Tick += delegate { _server.CheckWatchdog(); };
            _watchdog.Start();

            _tray.ShowBalloonTip(
                2500,
                "HID Remote Receiver",
                string.Format("Listening on {0}:{1} (UDP)", ip, port),
                ToolTipIcon.Info
            );
        }

        private void OnClientChanged(string clientIp)
        {
            SendOrPostCallback update = delegate
            {
                string ip = GetPrimaryLanIp();
                if (string.IsNullOrEmpty(clientIp))
                {
                    _clientItem.Text = "Phone: waiting for connection";
                    _tray.Text = TruncateTooltip(string.Format("HID Remote · {0}:{1}", ip, _port));
                }
                else
                {
                    _clientItem.Text = string.Format("Phone: {0}", clientIp);
                    _tray.Text = TruncateTooltip(string.Format("HID Remote · Connected ({0})", clientIp));
                }
            };
            if (_uiContext != null)
            {
                _uiContext.Post(update, null);
            }
            else
            {
                update(null);
            }
        }

        private void OnClipboardReceived(string text, bool autoPaste)
        {
            SendOrPostCallback apply = delegate
            {
                try
                {
                    Clipboard.SetDataObject(text ?? string.Empty, true, 5, 20);
                }
                catch
                {
                }
                if (autoPaste)
                {
                    _server.Input.SendCtrlV();
                }
            };
            if (_uiContext != null)
            {
                _uiContext.Post(apply, null);
            }
            else
            {
                apply(null);
            }
        }

        private void OnCopyIp(object sender, EventArgs e)
        {
            string ip = GetPrimaryLanIp();
            try
            {
                Clipboard.SetText(ip);
                _tray.ShowBalloonTip(1500, "HID Remote Receiver", string.Format("Copied {0}", ip), ToolTipIcon.Info);
            }
            catch
            {
            }
        }

        private void OnAllowFirewall(object sender, EventArgs e)
        {
            string args = string.Format(
                "advfirewall firewall delete rule name=\"HID Remote Receiver UDP {0}\" & netsh advfirewall firewall add rule name=\"HID Remote Receiver UDP {0}\" dir=in action=allow protocol=UDP localport={0} profile=private,domain",
                _port
            );
            ProcessStartInfo psi = new ProcessStartInfo();
            psi.FileName = "cmd.exe";
            psi.Arguments = "/c netsh " + args;
            psi.Verb = "runas";
            psi.WindowStyle = ProcessWindowStyle.Hidden;
            psi.UseShellExecute = true;
            try
            {
                Process p = Process.Start(psi);
                if (p != null)
                {
                    p.WaitForExit(10000);
                }
                _tray.ShowBalloonTip(
                    2000,
                    "HID Remote Receiver",
                    string.Format("Firewall rule added for UDP port {0}.", _port),
                    ToolTipIcon.Info
                );
            }
            catch
            {
                _tray.ShowBalloonTip(
                    2500,
                    "HID Remote Receiver",
                    "Firewall rule cancelled. Run as administrator if the phone cannot connect.",
                    ToolTipIcon.Warning
                );
            }
        }

        private void OnToggleStartup(object sender, EventArgs e)
        {
            try
            {
                using (RegistryKey key = Registry.CurrentUser.OpenSubKey(RunKeyPath, true))
                {
                    if (key == null) return;
                    if (IsStartupEnabled())
                    {
                        key.DeleteValue(RunValueName, false);
                        _startupItem.Checked = false;
                    }
                    else
                    {
                        key.SetValue(RunValueName, string.Format("\"{0}\"", Application.ExecutablePath));
                        _startupItem.Checked = true;
                    }
                }
            }
            catch
            {
            }
        }

        private static bool IsStartupEnabled()
        {
            try
            {
                using (RegistryKey key = Registry.CurrentUser.OpenSubKey(RunKeyPath, false))
                {
                    return key != null && key.GetValue(RunValueName) != null;
                }
            }
            catch
            {
                return false;
            }
        }

        private void OnExit(object sender, EventArgs e)
        {
            _watchdog.Stop();
            _watchdog.Dispose();
            _server.Dispose();
            _tray.Visible = false;
            _tray.Dispose();
            _icon.Dispose();
            ExitThread();
        }

        private static string TruncateTooltip(string text)
        {
            return text.Length <= 63 ? text : text.Substring(0, 63);
        }

        public static string GetPrimaryLanIp()
        {
            try
            {
                foreach (NetworkInterface ni in NetworkInterface.GetAllNetworkInterfaces())
                {
                    if (ni.OperationalStatus != OperationalStatus.Up) continue;
                    if (ni.NetworkInterfaceType == NetworkInterfaceType.Loopback ||
                        ni.NetworkInterfaceType == NetworkInterfaceType.Tunnel) continue;
                    IPInterfaceProperties props = ni.GetIPProperties();
                    if (props.GatewayAddresses.Count == 0) continue;
                    foreach (UnicastIPAddressInformation addr in props.UnicastAddresses)
                    {
                        if (addr.Address.AddressFamily == AddressFamily.InterNetwork &&
                            !IPAddress.IsLoopback(addr.Address))
                        {
                            return addr.Address.ToString();
                        }
                    }
                }
                foreach (IPAddress ip in Dns.GetHostAddresses(Dns.GetHostName()))
                {
                    if (ip.AddressFamily == AddressFamily.InterNetwork && !IPAddress.IsLoopback(ip))
                    {
                        return ip.ToString();
                    }
                }
            }
            catch
            {
            }
            return "127.0.0.1";
        }

        private static Icon CreateTrayIcon()
        {
            try
            {
                Icon associated = Icon.ExtractAssociatedIcon(Application.ExecutablePath);
                if (associated != null)
                {
                    return associated;
                }
            }
            catch
            {
            }

            Bitmap bmp = new Bitmap(32, 32);
            using (Graphics g = Graphics.FromImage(bmp))
            {
                g.SmoothingMode = SmoothingMode.AntiAlias;
                g.Clear(Color.Transparent);
                using (Brush bg = new SolidBrush(Color.FromArgb(255, 18, 22, 30)))
                {
                    g.FillEllipse(bg, 1, 1, 30, 30);
                }
                using (Pen ring = new Pen(Color.FromArgb(255, 34, 211, 238), 2.5f))
                {
                    g.DrawEllipse(ring, 2, 2, 28, 28);
                }
                Point[] cursor = new Point[]
                {
                    new Point(11, 8),
                    new Point(11, 23),
                    new Point(15, 19),
                    new Point(19, 25),
                    new Point(22, 23),
                    new Point(18, 17),
                    new Point(23, 17)
                };
                using (Brush fg = new SolidBrush(Color.FromArgb(255, 34, 211, 238)))
                {
                    g.FillPolygon(fg, cursor);
                }
            }
            IntPtr hIcon = bmp.GetHicon();
            Icon cloned = (Icon)Icon.FromHandle(hIcon).Clone();
            Native.DestroyIcon(hIcon);
            bmp.Dispose();
            return cloned;
        }
    }

    internal static class Program
    {
        private static int RunSelfTest()
        {
            if (!Console.IsOutputRedirected)
            {
                Native.AttachConsole(-1);
            }

            try
            {
                int inputSize = Marshal.SizeOf(typeof(Native.INPUT));
                if (inputSize != 40)
                {
                    Console.WriteLine(string.Format("SELF-TEST FAILED: sizeof(INPUT)={0}, expected 40", inputSize));
                    return 1;
                }

                using (UdpServer server = new UdpServer(0, false, null))
                {
                    server.Start();
                    int port = server.BoundPort;
                    IPEndPoint ep = new IPEndPoint(IPAddress.Loopback, port);

                    using (UdpClient client = new UdpClient())
                    {
                        client.Client.ReceiveTimeout = 2000;

                        // 1. Discover
                        byte[] discover = Protocol.EncodeDiscover();
                        client.Send(discover, discover.Length, ep);
                        IPEndPoint from = new IPEndPoint(IPAddress.Any, 0);
                        byte[] reply = client.Receive(ref from);
                        byte rType;
                        if (!Protocol.HasValidHeader(reply, reply.Length, out rType) || rType != Protocol.TYPE_DISCOVER_REPLY)
                        {
                            Console.WriteLine("SELF-TEST FAILED: bad DISCOVER_REPLY header");
                            return 2;
                        }
                        int replyPort = (reply[4] & 0xFF) | ((reply[5] & 0xFF) << 8);
                        int nameLen = reply[6] & 0xFF;
                        string name = Encoding.UTF8.GetString(reply, 7, nameLen);
                        if (replyPort != port || name != Environment.MachineName)
                        {
                            Console.WriteLine(string.Format("SELF-TEST FAILED: replyPort={0} name={1}", replyPort, name));
                            return 3;
                        }

                        // 2. Ping / Pong
                        byte[] ping = Protocol.EncodePing(0x1234);
                        client.Send(ping, ping.Length, ep);
                        byte[] pong = client.Receive(ref from);
                        if (!Protocol.HasValidHeader(pong, pong.Length, out rType) || rType != Protocol.TYPE_PONG)
                        {
                            Console.WriteLine("SELF-TEST FAILED: bad PONG header");
                            return 4;
                        }
                        int pongId = (pong[4] & 0xFF) | ((pong[5] & 0xFF) << 8);
                        if (pongId != 0x1234)
                        {
                            Console.WriteLine(string.Format("SELF-TEST FAILED: pongId={0}", pongId));
                            return 5;
                        }

                        // 3. Report decoding (non-injecting)
                        byte[] mouseRpt = Protocol.EncodeHidReport(1, 1, new byte[] { 0x09, 10, 246, 1, 0 });
                        client.Send(mouseRpt, mouseRpt.Length, ep);
                        byte[] keyRpt = Protocol.EncodeHidReport(1, 2, new byte[] { 0x02, 0x00, 0x04, 0x00, 0x00, 0x00, 0x00, 0x00 });
                        client.Send(keyRpt, keyRpt.Length, ep);
                        byte[] consRpt = Protocol.EncodeHidReport(1, 3, new byte[] { 0xCD, 0x00 });
                        client.Send(consRpt, consRpt.Length, ep);

                        // Wait briefly for loopback delivery
                        for (int i = 0; i < 40; i++)
                        {
                            if (server.Input.LastButtons == 0x09 &&
                                server.Input.LastModifiers == 0x02 &&
                                server.Input.HeldKeyCount == 1 &&
                                server.Input.LastConsumer == 0x00CD)
                            {
                                break;
                            }
                            Thread.Sleep(25);
                        }

                        if (server.Input.LastButtons != 0x09 ||
                            server.Input.LastModifiers != 0x02 ||
                            server.Input.HeldKeyCount != 1 ||
                            server.Input.LastConsumer != 0x00CD)
                        {
                            Console.WriteLine(string.Format(
                                "SELF-TEST FAILED: decoded buttons={0} mods={1} keys={2} consumer={3}",
                                server.Input.LastButtons,
                                server.Input.LastModifiers,
                                server.Input.HeldKeyCount,
                                server.Input.LastConsumer
                            ));
                            return 6;
                        }

                        // 4. Stale sequence ignored for buttons
                        byte[] staleMouse = Protocol.EncodeHidReport(0, 1, new byte[] { 0x00, 0, 0, 0, 0 });
                        client.Send(staleMouse, staleMouse.Length, ep);
                        Thread.Sleep(50);
                        if (server.Input.LastButtons != 0x09)
                        {
                            Console.WriteLine("SELF-TEST FAILED: stale mouse sequence overwrote buttons");
                            return 7;
                        }

                        // 5. BYE releases all held inputs
                        byte[] bye = new byte[] { Protocol.MAGIC_0, Protocol.MAGIC_1, Protocol.VERSION, Protocol.TYPE_BYE };
                        client.Send(bye, bye.Length, ep);
                        for (int i = 0; i < 40; i++)
                        {
                            if (!server.Input.HasHeldInputs) break;
                            Thread.Sleep(25);
                        }
                        if (server.Input.HasHeldInputs)
                        {
                            Console.WriteLine("SELF-TEST FAILED: BYE did not release held inputs");
                            return 8;
                        }

                        // 6. Same-IP new-port reconnect resets held buttons and sequences
                        byte[] highSeqMouse = Protocol.EncodeHidReport(5000, 1, new byte[] { 0x01, 0, 0, 0, 0 });
                        client.Send(highSeqMouse, highSeqMouse.Length, ep);
                        for (int i = 0; i < 40; i++)
                        {
                            if (server.Input.LastButtons == 0x01) break;
                            Thread.Sleep(25);
                        }
                        if (server.Input.LastButtons != 0x01)
                        {
                            Console.WriteLine("SELF-TEST FAILED: high-seq mouse press not applied");
                            return 9;
                        }

                        using (UdpClient client2 = new UdpClient())
                        {
                            client2.Client.ReceiveTimeout = 2000;
                            byte[] ping2 = Protocol.EncodePing(0x5678);
                            client2.Send(ping2, ping2.Length, ep);
                            byte[] pong2 = client2.Receive(ref from);
                            if (!Protocol.HasValidHeader(pong2, pong2.Length, out rType) || rType != Protocol.TYPE_PONG)
                            {
                                Console.WriteLine("SELF-TEST FAILED: reconnect PONG bad header");
                                return 10;
                            }
                            if (server.Input.HasHeldInputs)
                            {
                                Console.WriteLine("SELF-TEST FAILED: reconnect did not release held inputs");
                                return 11;
                            }

                            byte[] rightDown = Protocol.EncodeHidReport(0, 1, new byte[] { 0x02, 0, 0, 0, 0 });
                            client2.Send(rightDown, rightDown.Length, ep);
                            for (int i = 0; i < 40; i++)
                            {
                                if (server.Input.LastButtons == 0x02) break;
                                Thread.Sleep(25);
                            }
                            if (server.Input.LastButtons != 0x02)
                            {
                                Console.WriteLine("SELF-TEST FAILED: reconnect seq=0 right click dropped");
                                return 12;
                            }

                            byte[] rightUp = Protocol.EncodeHidReport(1, 1, new byte[] { 0x00, 0, 0, 0, 0 });
                            client2.Send(rightUp, rightUp.Length, ep);
                            for (int i = 0; i < 40; i++)
                            {
                                if (server.Input.LastButtons == 0) break;
                                Thread.Sleep(25);
                            }
                            if (server.Input.LastButtons != 0)
                            {
                                Console.WriteLine("SELF-TEST FAILED: reconnect seq=1 right release dropped");
                                return 13;
                            }

                            // 7. PONG advertises hi-res scroll and extended text capabilities
                            byte expectedFlags = (byte)(Protocol.FLAG_HIRES_SCROLL | Protocol.FLAG_EXTENDED_TEXT);
                            if (pong2.Length < 7 || (pong2[6] & expectedFlags) != expectedFlags)
                            {
                                Console.WriteLine("SELF-TEST FAILED: PONG missing capability flags");
                                return 14;
                            }

                            // 8. Hi-res scroll decoding and stale sequence drop
                            byte[] hiRes = Protocol.EncodeHiResScroll(5, -45, 30);
                            client2.Send(hiRes, hiRes.Length, ep);
                            for (int i = 0; i < 40; i++)
                            {
                                if (server.Input.LastHiResWheel == -45 && server.Input.LastHiResPan == 30) break;
                                Thread.Sleep(25);
                            }
                            if (server.Input.LastHiResWheel != -45 || server.Input.LastHiResPan != 30)
                            {
                                Console.WriteLine("SELF-TEST FAILED: hi-res scroll not decoded");
                                return 15;
                            }
                            byte[] staleHiRes = Protocol.EncodeHiResScroll(4, 120, 0);
                            client2.Send(staleHiRes, staleHiRes.Length, ep);
                            Thread.Sleep(50);
                            if (server.Input.LastHiResWheel != -45)
                            {
                                Console.WriteLine("SELF-TEST FAILED: stale hi-res scroll overwrote state");
                                return 16;
                            }

                            // 9. Unicode text decoding and stale sequence drop
                            string sampleText = "Hi \u4F60\u597D\n\b\uD83D\uDE80";
                            byte[] uni = Protocol.EncodeUnicodeText(1, sampleText);
                            client2.Send(uni, uni.Length, ep);
                            for (int i = 0; i < 40; i++)
                            {
                                if (server.Input.LastUnicodeText == sampleText) break;
                                Thread.Sleep(25);
                            }
                            if (server.Input.LastUnicodeText != sampleText)
                            {
                                Console.WriteLine("SELF-TEST FAILED: unicode text mismatch");
                                return 17;
                            }
                            byte[] staleUni = Protocol.EncodeUnicodeText(0, "stale");
                            client2.Send(staleUni, staleUni.Length, ep);
                            Thread.Sleep(50);
                            if (server.Input.LastUnicodeText != sampleText)
                            {
                                Console.WriteLine("SELF-TEST FAILED: stale unicode text overwrote state");
                                return 18;
                            }

                            // 10. Clipboard decoding and stale sequence drop
                            string clipText = "Clipboard \u4F60\u597D";
                            byte[] clip = Protocol.EncodeClipboard(1, clipText, true);
                            client2.Send(clip, clip.Length, ep);
                            for (int i = 0; i < 40; i++)
                            {
                                if (server.Input.LastClipboardText == clipText && server.Input.LastClipboardAutoPaste) break;
                                Thread.Sleep(25);
                            }
                            if (server.Input.LastClipboardText != clipText || !server.Input.LastClipboardAutoPaste)
                            {
                                Console.WriteLine("SELF-TEST FAILED: clipboard packet mismatch");
                                return 19;
                            }
                            byte[] staleClip = Protocol.EncodeClipboard(0, "old", false);
                            client2.Send(staleClip, staleClip.Length, ep);
                            Thread.Sleep(50);
                            if (server.Input.LastClipboardText != clipText)
                            {
                                Console.WriteLine("SELF-TEST FAILED: stale clipboard overwrote state");
                                return 20;
                            }
                        }
                    }
                }

                Console.WriteLine("SELF-TEST PASSED");
                return 0;
            }
            catch (Exception ex)
            {
                Console.WriteLine("SELF-TEST FAILED: " + ex.Message);
                return 99;
            }
        }

        [STAThread]
        private static int Main(string[] args)
        {
            int port = Protocol.DEFAULT_PORT;
            for (int i = 0; i < args.Length; i++)
            {
                if (string.Equals(args[i], "--self-test", StringComparison.OrdinalIgnoreCase))
                {
                    return RunSelfTest();
                }
                if (string.Equals(args[i], "--port", StringComparison.OrdinalIgnoreCase) && i + 1 < args.Length)
                {
                    int parsed;
                    if (int.TryParse(args[i + 1], out parsed) && parsed >= 1 && parsed <= 65535)
                    {
                        port = parsed;
                    }
                    i++;
                }
            }

            bool createdNew;
            using (Mutex mutex = new Mutex(true, "Local\\HidRemoteReceiverMutex", out createdNew))
            {
                if (!createdNew)
                {
                    MessageBox.Show(
                        "HID Remote Receiver is already running in the system tray.",
                        "HID Remote Receiver",
                        MessageBoxButtons.OK,
                        MessageBoxIcon.Information
                    );
                    return 0;
                }

                Application.EnableVisualStyles();
                Application.SetCompatibleTextRenderingDefault(false);
                Application.Run(new TrayAppContext(port));
                return 0;
            }
        }
    }
}
