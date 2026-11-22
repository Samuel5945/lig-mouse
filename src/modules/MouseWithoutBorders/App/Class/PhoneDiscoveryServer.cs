// Copyright (c) Microsoft Corporation
// The Microsoft Corporation licenses this file to you under the MIT license.
// See the LICENSE file in the project root for more information.

// <summary>
//     手机端（无界鼠标·手机端 app）UDP 自动发现应答服务。
//     手机在同一 WiFi 内广播 "MWB-DISCOVER"，本服务回 "MWB-ANSWER|{TcpPort}|{MachineName}"，
//     手机据此免手输 IP/端口直连主控通道（TcpPort+1）。
// </summary>

using System;
using System.Net;
using System.Net.Sockets;
using System.Text;
using System.Threading;

using MouseWithoutBorders.Core;

namespace MouseWithoutBorders.Class;

internal static class PhoneDiscoveryServer
{
    private const string ProbePrefix = "MWB-DISCOVER";
    private const string AnswerPrefix = "MWB-ANSWER|";

    private static UdpClient udp;
    private static System.Threading.Thread thread;
    private static int runningPort;
    private static volatile bool stopRequested;

    internal static void Start(int port)
    {
        if (runningPort == port && thread?.IsAlive == true)
        {
            return;
        }

        Stop();

        stopRequested = false;
        runningPort = port;
        thread = new System.Threading.Thread(() => Run(port))
        {
            IsBackground = true,
            Name = "PhoneDiscoveryServer",
        };
        thread.Start();
    }

    internal static void Stop()
    {
        stopRequested = true;
        try
        {
            udp?.Close();
        }
        catch
        {
        }

        udp = null;
        runningPort = 0;
    }

    private static void Run(int port)
    {
        try
        {
            udp = new UdpClient();
            udp.Client.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true);
            udp.Client.Bind(new IPEndPoint(IPAddress.Any, port));
            Logger.Log($"Phone discovery server listening on UDP {port}.");
        }
        catch (Exception e)
        {
            Logger.Log($"Phone discovery server failed to start on UDP {port}: {e.Message}");
            udp = null;
            return;
        }

        while (!stopRequested)
        {
            IPEndPoint remote;
            byte[] data;
            try
            {
                remote = new IPEndPoint(IPAddress.Any, 0);
                data = udp.Receive(ref remote);
            }
            catch (ObjectDisposedException)
            {
                break;
            }
            catch (SocketException se)
            {
                if (stopRequested)
                {
                    break;
                }

                Logger.Log($"Phone discovery receive: {se.Message}.");
                System.Threading.Thread.Sleep(200);
                continue;
            }

            try
            {
                string text = Encoding.ASCII.GetString(data, 0, data.Length);
                if (!text.StartsWith(ProbePrefix, StringComparison.Ordinal))
                {
                    continue;
                }

                // 手机要连的是主控通道（TcpPort+1）；Common.tcpPort 是剪贴板通道
                string answer = $"{AnswerPrefix}{Common.tcpPort + 1}|{Common.MachineName}";
                byte[] outBuf = Encoding.ASCII.GetBytes(answer);
                _ = udp.Send(outBuf, outBuf.Length, remote);
                Logger.LogDebug($"Phone discovery: answered {remote}.");
            }
            catch (Exception e)
            {
                Logger.Log($"Phone discovery reply: {e.Message}");
            }
        }
    }
}
