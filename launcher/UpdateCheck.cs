using System;
using System.Collections.Generic;
using System.IO;
using System.Net;
using System.Text;
using System.Web.Script.Serialization;

// 自动检查更新的最小实现：拉一份和官网共用的清单（ligdesign.win/mouse-update.json），
// 读出最新版本号与下载页，交给启动器决定要不要提示。
// 只用 .NET Framework 自带的东西（HttpWebRequest + JavaScriptSerializer），不引任何 NuGet。
internal sealed class RemoteRelease
{
    public string Version = string.Empty;
    public string Released = string.Empty;
    public string PageUrl = string.Empty;
    public List<string> Notes = new List<string>();
}

internal static class UpdateCheck
{
    // 清单与站点其它产品共用一套格式：version / releaseDate / notes / downloads{quark,baidu,site}。
    public const string ManifestUrl = "https://ligdesign.win/mouse-update.json";
    public const string FallbackPageUrl = "https://ligdesign.win/mouse";

    // 允许用环境变量顶掉清单地址，方便内网/本地自检。
    public static string ResolveManifestUrl()
    {
        string overridden = Environment.GetEnvironmentVariable("MWB_UPDATE_URL");
        return string.IsNullOrEmpty(overridden) ? ManifestUrl : overridden;
    }

    public static RemoteRelease Fetch(string url, int timeoutMs)
    {
        try
        {
            // .NET Framework 4.8 默认协议够新，但老机器上常被组策略压回 TLS 1.0，显式开 TLS 1.2。
            ServicePointManager.SecurityProtocol |= (SecurityProtocolType)3072;
        }
        catch
        {
        }

        var request = (HttpWebRequest)WebRequest.Create(url);
        request.Method = "GET";
        request.Timeout = timeoutMs;
        request.ReadWriteTimeout = timeoutMs;
        request.AllowAutoRedirect = true;
        request.CachePolicy = new System.Net.Cache.RequestCachePolicy(System.Net.Cache.RequestCacheLevel.NoCacheNoStore);
        request.UserAgent = "LigMouse/" + Launcher.AppVersion + " (Windows; +https://ligdesign.win/mouse)";
        request.Accept = "application/json";

        string body;
        using (var response = (HttpWebResponse)request.GetResponse())
        using (var stream = response.GetResponseStream())
        using (var reader = new StreamReader(stream, Encoding.UTF8))
        {
            body = reader.ReadToEnd();
        }

        return Parse(body);
    }

    public static RemoteRelease Parse(string json)
    {
        if (string.IsNullOrEmpty(json))
        {
            throw new InvalidDataException("清单为空");
        }

        var serializer = new JavaScriptSerializer();
        serializer.MaxJsonLength = 4 * 1024 * 1024;
        var root = serializer.DeserializeObject(json) as Dictionary<string, object>;
        if (root == null)
        {
            throw new InvalidDataException("清单不是 JSON 对象");
        }

        var release = new RemoteRelease();
        release.Version = GetString(root, "version").Trim().TrimStart('v', 'V');
        release.Released = GetString(root, "releaseDate").Trim();

        object downloadsObject;
        if (root.TryGetValue("downloads", out downloadsObject))
        {
            var downloads = downloadsObject as Dictionary<string, object>;
            if (downloads != null)
            {
                // 网盘链接会换，弹窗里只给稳定的产品页地址，省得发版就失效。
                release.PageUrl = FirstNonEmpty(
                    GetString(downloads, "site"),
                    GetString(downloads, "github"));
            }
        }

        if (string.IsNullOrEmpty(release.PageUrl))
        {
            release.PageUrl = FirstNonEmpty(GetString(root, "page"), FallbackPageUrl);
        }

        object notesObject;
        if (root.TryGetValue("notes", out notesObject))
        {
            var items = notesObject as object[];
            if (items != null)
            {
                foreach (object item in items)
                {
                    string line = (item as string ?? string.Empty).Trim();
                    if (line.Length > 0)
                    {
                        release.Notes.Add(line.TrimStart('•', '·').Trim());
                    }
                }
            }
            else
            {
                string single = (notesObject as string ?? string.Empty).Trim();
                if (single.Length > 0)
                {
                    release.Notes.Add(single);
                }
            }
        }

        if (!IsVersion(release.Version))
        {
            throw new InvalidDataException("清单里的 version 不合法：" + release.Version);
        }

        return release;
    }

    // "0.1"、"0.1.2"、"0.1.0.3" 都按缺位补 0 比较；非数字段直接判 0。
    public static int[] ParseVersion(string version)
    {
        var parts = new List<int>();
        foreach (string chunk in (version ?? string.Empty).Split('.'))
        {
            int value;
            parts.Add(int.TryParse(chunk.Trim(), out value) ? value : 0);
        }

        while (parts.Count < 4)
        {
            parts.Add(0);
        }

        return parts.ToArray();
    }

    public static bool IsVersion(string version)
    {
        if (string.IsNullOrEmpty(version))
        {
            return false;
        }

        foreach (char c in version)
        {
            if (!char.IsDigit(c) && c != '.')
            {
                return false;
            }
        }

        return char.IsDigit(version[0]);
    }

    // 远端比本地新返回正数，相同返回 0，远端更旧返回负数。
    public static int Compare(string remote, string local)
    {
        int[] a = ParseVersion(remote);
        int[] b = ParseVersion(local);
        for (int i = 0; i < a.Length && i < b.Length; i++)
        {
            if (a[i] != b[i])
            {
                return a[i] > b[i] ? 1 : -1;
            }
        }

        return 0;
    }

    private static string GetString(Dictionary<string, object> map, string key)
    {
        object value;
        if (map != null && map.TryGetValue(key, out value) && value != null)
        {
            return Convert.ToString(value);
        }

        return string.Empty;
    }

    private static string FirstNonEmpty(params string[] values)
    {
        foreach (string value in values)
        {
            if (!string.IsNullOrEmpty(value) && value.Trim().Length > 0)
            {
                return value.Trim();
            }
        }

        return string.Empty;
    }
}
