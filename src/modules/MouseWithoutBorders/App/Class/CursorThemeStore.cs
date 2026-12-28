// Copyright (c) Microsoft Corporation
// The Microsoft Corporation licenses this file to you under the MIT license.
// See the LICENSE file in the project root for more information.

// <summary>
//     指针主题仓库：内置主题（随程序内嵌，首次使用解包）+ 用户导入主题（本地目录）。
//     主题从写死的枚举改成「可增删的集合」，只有默认（system）不可删除：
//     - 内置主题删除后记在 themes\hidden.txt，可从设置页一键恢复；
//     - 导入主题放在 themes\{id}\，删除即整目录移除；
//     - 导入接受文件夹或 zip，按文件名映射到 17 个 OCR 角色（英文/中文/Windows
//       aero 常见命名都认），必需 Arrow（箭头），其余缺失的角色沿用系统光标。
//     缩略图与 17 角色预览条按需从光标文件解码合成（不依赖构建时静态 PNG），
//     这样导入的任何主题都能在设置页看到真实预览。
// </summary>

using System;
using System.Collections.Generic;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.Globalization;
using System.IO;
using System.IO.Compression;
using System.Linq;
using System.Resources;
using System.Text;

using MouseWithoutBorders.Core;

namespace MouseWithoutBorders.Class;

internal sealed class CursorThemeInfo
{
    internal string Id { get; init; }

    internal string NameZh { get; init; }

    internal string NameEn { get; init; }

    internal string SubZh { get; init; }

    internal string SubEn { get; init; }

    internal bool Builtin { get; init; }

    internal int RoleCount { get; init; }
}

internal static class CursorThemeStore
{
    internal const string SystemId = "system";

    // 资产版本：内置主题解包目录的 .version 戳。改了内嵌光标就 +1，强制重新释放。
    // v10：cat 按 alpha 生成 AND 掩码修黑底；v11：母版统一方形槽位，修 SizeNS/IBeam
    // 等竖图合成被裁下半截；v12：cat IBeam 收窄减薄（橘节虎斑）；
    // v13：cat Person 首版翘尾（长尾比例不自然，已弃用）；
    // v14：cat Person 改为左侧臀后贴地伸出的自然短尾，热点仍为尾尖。
    // v15：修正内置主题热点（cat Pin/Hand/Person/No、frog Arrow/Help/AppStarting/NWPen/
    // UpArrow/Hand/Pin/Person、chibi UpArrow/Pin/Person、pixel Wait），确保热点落在视觉尖端上。
    internal const int AssetVersion = 15;

    private const string AssetFolder = "cursors";     // 内置主题解包目录
    private const string ImportRootName = "themes";   // 导入主题仓库
    private const string HiddenFile = "hidden.txt";   // 被删除的内置主题 id
    private const string MetaFile = "theme.txt";

    // 17 个角色，顺序与 PointerFx.Roles 一致（后者带 OCR id，负责实际替换）
    internal static readonly string[] RoleFiles =
    {
        "Arrow.cur", "Help.cur", "AppStarting.ani", "Wait.ani", "Crosshair.cur",
        "IBeam.cur", "NWPen.cur", "No.cur", "SizeNS.cur", "SizeWE.cur",
        "SizeNWSE.cur", "SizeNESW.cur", "SizeAll.cur", "UpArrow.cur", "Hand.cur",
        "Pin.cur", "Person.cur",
    };

    // 「默认」主题没有素材目录，预览用系统当前方案（注册表 HKCU\Control Panel\Cursors），
// 键名顺序与 RoleFiles 对齐；注册表缺项时退回 Windows 默认方案文件名。
    private static readonly string[] SystemRoles =
    {
        "Arrow", "Help", "AppStarting", "Wait", "Crosshair",
        "IBeam", "NWPen", "No", "SizeNS", "SizeWE",
        "SizeNWSE", "SizeNESW", "SizeAll", "UpArrow", "Hand",
        "Pin", "Person",
    };

    private static readonly string[] SystemDefaults =
    {
        "aero_arrow.cur", "aero_helpsel.cur", "aero_working.ani", "aero_busy.ani", "cross_r.cur",
        "beam_r.cur", "aero_pen.cur", "aero_unavail.cur", "aero_ns.cur", "aero_ew.cur",
        "aero_nwse.cur", "aero_nesw.cur", "aero_move.cur", "aero_up.cur", "aero_link.cur",
        "aero_pin.cur", "aero_person.cur",
    };

    private static readonly (string Id, string NameZh, string NameEn, string SubZh, string SubEn)[] Builtins =
    {
        ("chibi", "猫咪", "Chibi", "Q 版猫 + 指针", "Chibi cat"),
        ("pixel", "像素", "Pixel", "32px 网格", "32px grid"),
        ("frog", "青蛙", "Frog", "Q 版蛙 + 双向拖拽", "Chibi frog"),
        ("round", "圆润", "Rounded", "Aero 拓扑 + 圆角", "Aero, rounded"),
        ("cat", "橘猫", "Orange cat", "整套手绘橘猫", "Hand-drawn cat set"),
    };

    // 文件名 -> 角色。键已归一化（小写、去掉 aero 前缀、分隔符压成空格）。
    private static readonly Dictionary<string, string> Aliases = new(StringComparer.Ordinal)
    {
        ["arrow"] = "Arrow.cur",
        ["normal"] = "Arrow.cur",
        ["normal select"] = "Arrow.cur",
        ["pointer"] = "Arrow.cur",
        ["箭头"] = "Arrow.cur",
        ["正常选择"] = "Arrow.cur",
        ["默认"] = "Arrow.cur",

        ["ibeam"] = "IBeam.cur",
        ["beam"] = "IBeam.cur",
        ["beam r"] = "IBeam.cur",
        ["beam l"] = "IBeam.cur",
        ["text"] = "IBeam.cur",
        ["text select"] = "IBeam.cur",
        ["textselect"] = "IBeam.cur",
        ["输入"] = "IBeam.cur",
        ["文本选择"] = "IBeam.cur",

        ["hand"] = "Hand.cur",
        ["link"] = "Hand.cur",
        ["link select"] = "Hand.cur",
        ["手型"] = "Hand.cur",
        ["链接选择"] = "Hand.cur",

        ["wait"] = "Wait.ani",
        ["busy"] = "Wait.ani",
        ["忙"] = "Wait.ani",
        ["忙碌"] = "Wait.ani",
        ["等待"] = "Wait.ani",

        ["appstarting"] = "AppStarting.ani",
        ["app starting"] = "AppStarting.ani",
        ["working"] = "AppStarting.ani",
        ["working in background"] = "AppStarting.ani",
        ["后台运行"] = "AppStarting.ani",
        ["后台"] = "AppStarting.ani",

        ["crosshair"] = "Crosshair.cur",
        ["cross"] = "Crosshair.cur",
        ["precision"] = "Crosshair.cur",
        ["precision select"] = "Crosshair.cur",
        ["十字"] = "Crosshair.cur",
        ["精确选择"] = "Crosshair.cur",

        ["no"] = "No.cur",
        ["unavail"] = "No.cur",
        ["unavailable"] = "No.cur",
        ["not allowed"] = "No.cur",
        ["不可用"] = "No.cur",
        ["禁止"] = "No.cur",

        ["pen"] = "NWPen.cur",
        ["nwpen"] = "NWPen.cur",
        ["handwriting"] = "NWPen.cur",
        ["手写"] = "NWPen.cur",

        ["help"] = "Help.cur",
        ["helpsel"] = "Help.cur",
        ["help select"] = "Help.cur",
        ["帮助"] = "Help.cur",
        ["帮助选择"] = "Help.cur",

        ["person"] = "Person.cur",
        ["人员"] = "Person.cur",

        ["pin"] = "Pin.cur",
        ["location"] = "Pin.cur",
        ["location select"] = "Pin.cur",
        ["位置选择"] = "Pin.cur",
        ["定位"] = "Pin.cur",

        ["uparrow"] = "UpArrow.cur",
        ["up"] = "UpArrow.cur",
        ["alternate select"] = "UpArrow.cur",
        ["向上"] = "UpArrow.cur",
        ["候选"] = "UpArrow.cur",

        ["sizens"] = "SizeNS.cur",
        ["ns"] = "SizeNS.cur",
        ["vert"] = "SizeNS.cur",
        ["vertical"] = "SizeNS.cur",
        ["vertical resize"] = "SizeNS.cur",
        ["垂直"] = "SizeNS.cur",
        ["垂直调整大小"] = "SizeNS.cur",

        ["sizewe"] = "SizeWE.cur",
        ["we"] = "SizeWE.cur",
        ["horz"] = "SizeWE.cur",
        ["horizontal"] = "SizeWE.cur",
        ["horizontal resize"] = "SizeWE.cur",
        ["水平"] = "SizeWE.cur",
        ["水平调整大小"] = "SizeWE.cur",

        ["sizenwse"] = "SizeNWSE.cur",
        ["nwse"] = "SizeNWSE.cur",
        ["dgn1"] = "SizeNWSE.cur",
        ["diagonal 1"] = "SizeNWSE.cur",
        ["diagonal resize 1"] = "SizeNWSE.cur",
        ["沿对角线调整大小 1"] = "SizeNWSE.cur",

        ["sizenesw"] = "SizeNESW.cur",
        ["nesw"] = "SizeNESW.cur",
        ["dgn2"] = "SizeNESW.cur",
        ["diagonal 2"] = "SizeNESW.cur",
        ["diagonal resize 2"] = "SizeNESW.cur",
        ["沿对角线调整大小 2"] = "SizeNESW.cur",

        ["sizeall"] = "SizeAll.cur",
        ["all"] = "SizeAll.cur",
        ["move"] = "SizeAll.cur",
        ["move cursor"] = "SizeAll.cur",
        ["移动"] = "SizeAll.cur",
    };

    // 归一化后仍认不出来时的关键字兜底，顺序从具体到宽泛
    private static readonly (string Hint, string File)[] KeywordHints =
    {
        ("nwse", "SizeNWSE.cur"),
        ("nesw", "SizeNESW.cur"),
        ("diagonal", "SizeNWSE.cur"),
        ("sizeall", "SizeAll.cur"),
        ("sizenser", "SizeNS.cur"),
        ("sizewe", "SizeWE.cur"),
        ("vertical", "SizeNS.cur"),
        ("horizontal", "SizeWE.cur"),
        ("resize", "SizeAll.cur"),
        ("ibeam", "IBeam.cur"),
        ("beam", "IBeam.cur"),
        ("text", "IBeam.cur"),
        ("link", "Hand.cur"),
        ("hand", "Hand.cur"),
        ("busy", "Wait.ani"),
        ("wait", "Wait.ani"),
        ("working", "AppStarting.ani"),
        ("start", "AppStarting.ani"),
        ("cross", "Crosshair.cur"),
        ("unavail", "No.cur"),
        ("forbid", "No.cur"),
        ("pen", "NWPen.cur"),
        ("help", "Help.cur"),
        ("person", "Person.cur"),
        ("pin", "Pin.cur"),
        ("arrow", "Arrow.cur"),
        ("move", "SizeAll.cur"),
    };

    private static readonly object CacheGate = new();
    private static readonly Dictionary<string, string> ThumbCache = new(StringComparer.Ordinal);
    private static readonly Dictionary<string, string> PreviewCache = new(StringComparer.Ordinal);

    private static HashSet<string> hidden;

    // ---------- 路径 ----------

    private static string AssetRoot => Path.Combine(I18n.GetDirectory(), AssetFolder);

    private static string ImportRoot => Path.Combine(I18n.GetDirectory(), ImportRootName);

    private static string HiddenPath => Path.Combine(ImportRoot, HiddenFile);

    internal static bool IsBuiltin(string id) =>
        Builtins.Any(b => string.Equals(b.Id, id, StringComparison.OrdinalIgnoreCase));

    internal static bool IsSystem(string id) =>
        string.IsNullOrEmpty(id) || string.Equals(id, SystemId, StringComparison.OrdinalIgnoreCase);

    /// <summary>内置主题的内嵌资源子目录名与 resources 键一致。</summary>
    private static string CanonicalId(string id)
    {
        foreach ((string bid, _, _, _, _) in Builtins)
        {
            if (string.Equals(bid, id, StringComparison.OrdinalIgnoreCase))
            {
                return bid;
            }
        }

        return id;
    }

    // ---------- 主题清单 ----------

    internal static List<CursorThemeInfo> All()
    {
        HashSet<string> skip = Hidden();
        List<CursorThemeInfo> list = new()
        {
            new CursorThemeInfo
            {
                Id = SystemId,
                NameZh = "默认",
                NameEn = "Default",
                SubZh = "系统原样",
                SubEn = "System",
                Builtin = true,
                RoleCount = RoleFiles.Length,
            },
        };

        foreach ((string id, string zh, string en, string subZh, string subEn) in Builtins)
        {
            if (skip.Contains(id))
            {
                continue;
            }

            list.Add(new CursorThemeInfo
            {
                Id = id,
                NameZh = zh,
                NameEn = en,
                SubZh = subZh,
                SubEn = subEn,
                Builtin = true,
                RoleCount = RoleFiles.Length,
            });
        }

        // 导入主题：按目录名排序，名称以 theme.txt 为准
        try
        {
            if (Directory.Exists(ImportRoot))
            {
                foreach (string dir in Directory.GetDirectories(ImportRoot).OrderBy(
                    d => Path.GetFileName(d), StringComparer.CurrentCultureIgnoreCase))
                {
                    string id = Path.GetFileName(dir);
                    if (string.Equals(id, SystemId, StringComparison.OrdinalIgnoreCase))
                    {
                        continue;
                    }

                    int roles = RoleFiles.Count(f => File.Exists(Path.Combine(dir, f)));
                    if (roles == 0)
                    {
                        continue;
                    }

                    string name = ReadMetaName(dir) ?? id;
                    list.Add(new CursorThemeInfo
                    {
                        Id = id,
                        NameZh = name,
                        NameEn = name,
                        SubZh = "导入 · " + roles + " 个指针",
                        SubEn = "Imported · " + roles + " cursors",
                        Builtin = false,
                        RoleCount = roles,
                    });
                }
            }
        }
        catch (Exception e)
        {
            Core.Logger.Log("CursorThemeStore: enumerate imported failed: " + e.Message);
        }

        return list;
    }

    internal static bool Exists(string id) =>
        All().Any(t => string.Equals(t.Id, id, StringComparison.OrdinalIgnoreCase));

    private static HashSet<string> Hidden()
    {
        if (hidden != null)
        {
            return hidden;
        }

        hidden = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        try
        {
            if (File.Exists(HiddenPath))
            {
                foreach (string line in File.ReadAllLines(HiddenPath))
                {
                    string id = line.Trim();
                    if (id.Length > 0)
                    {
                        _ = hidden.Add(id);
                    }
                }
            }
        }
        catch (Exception e)
        {
            Core.Logger.Log("CursorThemeStore: read hidden failed: " + e.Message);
        }

        return hidden;
    }

    private static void SaveHidden()
    {
        try
        {
            _ = Directory.CreateDirectory(ImportRoot);
            File.WriteAllLines(HiddenPath, Hidden().OrderBy(x => x, StringComparer.Ordinal));
        }
        catch (Exception e)
        {
            Core.Logger.Log("CursorThemeStore: write hidden failed: " + e.Message);
        }
    }

    private static string ReadMetaName(string dir)
    {
        try
        {
            string path = Path.Combine(dir, MetaFile);
            if (!File.Exists(path))
            {
                return null;
            }

            foreach (string line in File.ReadAllLines(path))
            {
                int eq = line.IndexOf('=');
                if (eq > 0 && line[..eq].Trim() == "name")
                {
                    string value = line[(eq + 1)..].Trim();
                    return value.Length == 0 ? null : value;
                }
            }
        }
        catch
        {
        }

        return null;
    }

    // ---------- 目录（内置按需解包，导入直接用仓库目录） ----------

    /// <summary>主题实际光标目录；不可用时返回 null。</summary>
    internal static string EnsureDir(string id)
    {
        if (IsSystem(id))
        {
            return null;
        }

        id = CanonicalId(id);
        return IsBuiltin(id) ? Materialize(id) : ImportedDir(id);
    }

    private static string ImportedDir(string id)
    {
        string dir = Path.Combine(ImportRoot, id);
        return Directory.Exists(dir) ? dir : null;
    }

    /// <summary>按目标尺寸合成出的单尺寸光标缓存目录。</summary>
    internal static string SynthDir(string id) =>
        Path.Combine(I18n.GetDirectory(), AssetFolder, CanonicalId(id) + "-rt");

    private static string Materialize(string id)
    {
        string dir = Path.Combine(AssetRoot, id);
        try
        {
            _ = Directory.CreateDirectory(dir);
            string stamp = Path.Combine(dir, ".version");
            bool fresh = File.Exists(stamp)
                && File.ReadAllText(stamp).Trim() == AssetVersion.ToString(CultureInfo.InvariantCulture);

            string resName = FindResourceName();
            if (resName == null)
            {
                Core.Logger.Log("CursorThemeStore: CursorThemes resource not found");
                return null;
            }

            ResourceManager rm = new(resName, typeof(CursorThemeStore).Assembly); // ResourceManager 不实现 IDisposable
            foreach (string file in RoleFiles)
            {
                string target = Path.Combine(dir, file);
                if (fresh && File.Exists(target))
                {
                    continue;
                }

                if (rm.GetObject(id + "/" + file) is not byte[] bytes || bytes.Length == 0)
                {
                    Core.Logger.Log($"CursorThemeStore: missing asset {id}/{file}");
                    return null;
                }

                File.WriteAllBytes(target, bytes);
            }

            File.WriteAllText(stamp, AssetVersion.ToString(CultureInfo.InvariantCulture));
            return dir;
        }
        catch (Exception e)
        {
            Core.Logger.Log("CursorThemeStore: materialize failed: " + e.Message);
            return null;
        }
    }

    private static string FindResourceName()
    {
        foreach (string name in typeof(CursorThemeStore).Assembly.GetManifestResourceNames())
        {
            if (name.EndsWith("CursorThemes.resources", StringComparison.OrdinalIgnoreCase))
            {
                return name[..^".resources".Length];
            }
        }

        return null;
    }

    // ---------- 导入 / 删除 / 恢复 ----------

    /// <summary>从文件夹导入。返回新主题 id 与匹配到的角色数。</summary>
    internal static (string Id, int Roles) ImportFolder(string sourceDir, string name)
    {
        if (string.IsNullOrWhiteSpace(sourceDir) || !Directory.Exists(sourceDir))
        {
            throw new InvalidOperationException(I18n.T("文件夹不存在", "Folder not found"));
        }

        Dictionary<string, string> mapped = MapFiles(sourceDir);
        if (!mapped.ContainsKey("Arrow.cur"))
        {
            throw new InvalidOperationException(I18n.T(
                "没有找到箭头指针（Arrow.cur / aero_arrow.cur 等），无法作为一套主题导入",
                "No arrow cursor found (Arrow.cur / aero_arrow.cur …), so this can't be imported as a set"));
        }

        string display = string.IsNullOrWhiteSpace(name) ? new DirectoryInfo(sourceDir).Name : name.Trim();
        string id = UniqueId(Slug(display));
        string dir = Path.Combine(ImportRoot, id);
        _ = Directory.CreateDirectory(dir);

        foreach ((string role, string src) in mapped)
        {
            File.Copy(src, Path.Combine(dir, role), overwrite: true);
        }

        WriteMeta(dir, display);
        Invalidate(id);
        Core.Logger.Log($"CursorThemeStore: imported {display} -> {id} ({mapped.Count} roles)");
        return (id, mapped.Count);
    }

    /// <summary>从 zip 导入（解到临时目录后走同一套映射）。</summary>
    internal static (string Id, int Roles) ImportZip(string zipPath)
    {
        if (!File.Exists(zipPath))
        {
            throw new InvalidOperationException(I18n.T("压缩包不存在", "Archive not found"));
        }

        string temp = Path.Combine(Path.GetTempPath(), "mwb-theme-" + Guid.NewGuid().ToString("N"));
        try
        {
            _ = Directory.CreateDirectory(temp);
            using (ZipArchive archive = ZipFile.OpenRead(zipPath))
            {
                foreach (ZipArchiveEntry entry in archive.Entries)
                {
                    // 只取光标文件，扁平化到临时目录（主题包里常有子目录）
                    string ext = Path.GetExtension(entry.Name);
                    if (ext.Length == 0
                        || (!ext.Equals(".cur", StringComparison.OrdinalIgnoreCase)
                            && !ext.Equals(".ani", StringComparison.OrdinalIgnoreCase)))
                    {
                        continue;
                    }

                    string target = Path.Combine(temp, entry.Name);
                    if (File.Exists(target))
                    {
                        continue; // 同名先到先得
                    }

                    entry.ExtractToFile(target);
                }
            }

            string name = Path.GetFileNameWithoutExtension(zipPath);
            return ImportFolder(temp, name);
        }
        finally
        {
            try
            {
                if (Directory.Exists(temp))
                {
                    Directory.Delete(temp, recursive: true);
                }
            }
            catch
            {
            }
        }
    }

    /// <summary>删除主题：内置记为隐藏（可恢复），导入整目录移除。</summary>
    internal static void Delete(string id)
    {
        if (IsSystem(id))
        {
            throw new InvalidOperationException(I18n.T("默认指针不可删除", "The default pointer can't be deleted"));
        }

        id = CanonicalId(id);
        if (IsBuiltin(id))
        {
            _ = Hidden().Add(id);
            SaveHidden();
            TryDeleteDir(Path.Combine(AssetRoot, id));
            TryDeleteDir(SynthDir(id));
        }
        else
        {
            string dir = Path.Combine(ImportRoot, id);
            if (!Directory.Exists(dir))
            {
                throw new InvalidOperationException(I18n.T("主题不存在", "Theme not found"));
            }

            TryDeleteDir(dir);
            TryDeleteDir(Path.Combine(AssetRoot, id + "-rt"));
        }

        Invalidate(id);
        Core.Logger.Log($"CursorThemeStore: deleted {id}");
    }

    internal static void RestoreBuiltins()
    {
        Hidden().Clear();
        SaveHidden();
        PreviewCache.Clear();
        ThumbCache.Clear();
        Core.Logger.Log("CursorThemeStore: builtin themes restored");
    }

    private static void TryDeleteDir(string dir)
    {
        try
        {
            if (Directory.Exists(dir))
            {
                Directory.Delete(dir, recursive: true);
            }
        }
        catch (Exception e)
        {
            Core.Logger.Log($"CursorThemeStore: delete {dir} failed: {e.Message}");
        }
    }

    private static void Invalidate(string id)
    {
        lock (CacheGate)
        {
            _ = ThumbCache.Remove(id);
            _ = PreviewCache.Remove(id);
        }
    }

    private static Dictionary<string, string> MapFiles(string dir)
    {
        Dictionary<string, string> mapped = new(StringComparer.Ordinal);
        IEnumerable<string> files;
        try
        {
            files = Directory.EnumerateFiles(dir, "*", SearchOption.TopDirectoryOnly)
                .Concat(Directory.EnumerateFiles(dir, "*", SearchOption.AllDirectories)
                    .Where(p => !string.Equals(Path.GetDirectoryName(p), dir, StringComparison.OrdinalIgnoreCase)))
                .OrderBy(p => p.Count(c => c == Path.DirectorySeparatorChar)) // 浅层优先
                .ThenBy(p => p.Length);
        }
        catch (Exception e)
        {
            throw new InvalidOperationException(I18n.T("读取文件夹失败：", "Reading the folder failed: ") + e.Message);
        }

        foreach (string path in files)
        {
            string ext = Path.GetExtension(path);
            if (!ext.Equals(".cur", StringComparison.OrdinalIgnoreCase)
                && !ext.Equals(".ani", StringComparison.OrdinalIgnoreCase))
            {
                continue;
            }

            // 已经明确命名成角色文件名的最优先
            string exact = RoleFiles.FirstOrDefault(
                f => string.Equals(f, Path.GetFileName(path), StringComparison.OrdinalIgnoreCase));
            string role = exact ?? MatchRole(Path.GetFileNameWithoutExtension(path));
            if (role == null || mapped.ContainsKey(role))
            {
                continue;
            }

            // 动画角色优先保留 .ani：静态 .cur 放不进动画槽
            if (role.EndsWith(".ani", StringComparison.OrdinalIgnoreCase)
                && !ext.Equals(".ani", StringComparison.OrdinalIgnoreCase))
            {
                continue;
            }

            mapped[role] = path;
        }

        return mapped;
    }

    internal static string MatchRole(string stem)
    {
        string key = Normalize(stem);
        if (Aliases.TryGetValue(key, out string file))
        {
            return file;
        }

        foreach ((string hint, string target) in KeywordHints)
        {
            if (key.Contains(hint, StringComparison.Ordinal))
            {
                return target;
            }
        }

        return null;
    }

    private static string Normalize(string stem)
    {
        string s = stem.Trim().ToLowerInvariant();
        s = s.Replace('_', ' ').Replace('-', ' ').Replace('.', ' ');
        if (s.StartsWith("aero ", StringComparison.Ordinal))
        {
            s = s[5..];
        }

        while (s.Contains("  ", StringComparison.Ordinal))
        {
            s = s.Replace("  ", " ", StringComparison.Ordinal);
        }

        return s.Trim();
    }

    private static string Slug(string name)
    {
        StringBuilder sb = new();
        foreach (char c in name.Trim().ToLowerInvariant())
        {
            if (char.IsLetterOrDigit(c))
            {
                sb.Append(c);
            }
            else if (c is ' ' or '_' or '-' or '.')
            {
                sb.Append('-');
            }
        }

        string slug = sb.ToString().Trim('-');
        while (slug.Contains("--", StringComparison.Ordinal))
        {
            slug = slug.Replace("--", "-", StringComparison.Ordinal);
        }

        if (slug.Length == 0)
        {
            slug = "theme";
        }

        return slug.Length > 40 ? slug[..40] : slug;
    }

    private static string UniqueId(string baseId)
    {
        string id = baseId;
        int n = 2;
        while (Directory.Exists(Path.Combine(ImportRoot, id)) || IsBuiltin(id)
            || string.Equals(id, SystemId, StringComparison.OrdinalIgnoreCase))
        {
            id = baseId + "-" + n.ToString(CultureInfo.InvariantCulture);
            n++;
        }

        return id;
    }

    private static void WriteMeta(string dir, string name)
    {
        try
        {
            File.WriteAllLines(Path.Combine(dir, MetaFile), new[] { "name=" + name });
        }
        catch (Exception e)
        {
            Core.Logger.Log("CursorThemeStore: write meta failed: " + e.Message);
        }
    }

    // ---------- 缩略图 / 预览条 ----------

    internal static string ThumbDataUrl(string id)
    {
        string key = CanonicalId(id);
        lock (CacheGate)
        {
            if (ThumbCache.TryGetValue(key, out string cached))
            {
                return cached;
            }
        }

        string dir = EnsureDir(id);
        bool system = IsSystem(id);
        if (dir == null && !system)
        {
            return null;
        }

        // 卡片只放一枚代表指针：橘猫用全身猫（Hand），其余用箭头
        string pick = key == "cat" ? "Hand.cur" : "Arrow.cur";
        string path = system
            ? SystemRolePath(0)
            : Path.Combine(dir, pick);
        if (!File.Exists(path) && !system)
        {
            path = RoleFiles.Select(f => Path.Combine(dir, f)).FirstOrDefault(File.Exists);
        }

        if (string.IsNullOrEmpty(path) || !File.Exists(path))
        {
            return null;   // 默认主题也只认上面兜底过的路径
        }

        string url = null;
        try
        {
            using Bitmap bmp = new(96, 96, PixelFormat.Format32bppArgb);
            using (Graphics g = Graphics.FromImage(bmp))
            {
                g.Clear(Color.Transparent);
                DrawFitted(g, path, new Rectangle(0, 0, 96, 96), 80);
            }

            url = ToDataUrl(bmp);
        }
        catch (Exception e)
        {
            Core.Logger.Log($"CursorThemeStore: thumb {id} failed: {e.Message}");
        }

        if (url != null)
        {
            lock (CacheGate)
            {
                ThumbCache[key] = url;
            }
        }

        return url;
    }

    internal static string PreviewDataUrl(string id)
    {
        string key = CanonicalId(id);
        lock (CacheGate)
        {
            if (PreviewCache.TryGetValue(key, out string cached))
            {
                return cached;
            }
        }

        string dir = EnsureDir(id);
        bool system = IsSystem(id);
        if (dir == null && !system)
        {
            return null;
        }

        const int cell = 144;
        const int cols = 6;
        int rows = (RoleFiles.Length + cols - 1) / cols;
        string url = null;
        try
        {
            using Bitmap bmp = new(cols * cell, rows * cell, PixelFormat.Format32bppArgb);
            using (Graphics g = Graphics.FromImage(bmp))
            {
                g.Clear(Color.Transparent);
                for (int i = 0; i < RoleFiles.Length; i++)
                {
                    string path = system ? SystemRolePath(i) : Path.Combine(dir, RoleFiles[i]);
                    if (path == null || !File.Exists(path))
                    {
                        continue;
                    }

                    Rectangle rect = new((i % cols) * cell, i / cols * cell, cell, cell);
                    DrawFitted(g, path, rect, 106);
                }
            }

            url = ToDataUrl(bmp);
        }
        catch (Exception e)
        {
            Core.Logger.Log($"CursorThemeStore: preview {id} failed: {e.Message}");
        }

        if (url != null)
        {
            lock (CacheGate)
            {
                PreviewCache[key] = url;
            }
        }

        return url;
    }

    /// <summary>系统当前方案里的对应光标；缺失返回 null。</summary>
    private static string SystemRolePath(int index)
    {
        if (index < 0 || index >= SystemRoles.Length)
        {
            return null;
        }

        try
        {
            using Microsoft.Win32.RegistryKey key = Microsoft.Win32.Registry.CurrentUser
                .OpenSubKey(@"Control Panel\Cursors");
            if (key?.GetValue(SystemRoles[index]) is string configured && configured.Trim().Length > 0)
            {
                string expanded = Environment.ExpandEnvironmentVariables(configured.Trim());
                if (File.Exists(expanded))
                {
                    return expanded;
                }
            }
        }
        catch
        {
        }

        string path = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.Windows), "Cursors", SystemDefaults[index]);
        return File.Exists(path) ? path : null;
    }

    /// <summary>按内容长边归一绘制到格子中央（与实机各角色视觉占比一致）。</summary>
    private static void DrawFitted(Graphics g, string path, Rectangle cell, int longSide)
    {
        using Bitmap src = DecodeCursor(path);
        if (src == null)
        {
            return;
        }

        Rectangle bbox = AlphaBounds(src);
        Rectangle crop = bbox.IsEmpty ? new Rectangle(0, 0, src.Width, src.Height) : bbox;
        float k = (float)longSide / Math.Max(crop.Width, crop.Height);
        int w = Math.Max(1, (int)Math.Round(crop.Width * k));
        int h = Math.Max(1, (int)Math.Round(crop.Height * k));
        int x = cell.X + ((cell.Width - w) / 2);
        int y = cell.Y + ((cell.Height - h) / 2);

        InterpolationMode old = g.InterpolationMode;
        g.InterpolationMode = InterpolationMode.HighQualityBicubic;
        g.PixelOffsetMode = PixelOffsetMode.HighQuality;
        g.DrawImage(src, new Rectangle(x, y, w, h), crop, GraphicsUnit.Pixel);
        g.InterpolationMode = old;
    }

    private static Rectangle AlphaBounds(Bitmap bmp)
    {
        int w = bmp.Width, h = bmp.Height;
        BitmapData data = bmp.LockBits(new Rectangle(0, 0, w, h), ImageLockMode.ReadOnly, PixelFormat.Format32bppArgb);
        try
        {
            int minX = w, minY = h, maxX = -1, maxY = -1;
            unsafe
            {
                byte* p0 = (byte*)data.Scan0;
                for (int y = 0; y < h; y++)
                {
                    byte* row = p0 + (y * data.Stride);
                    for (int x = 0; x < w; x++)
                    {
                        if (row[(x * 4) + 3] > 24)
                        {
                            if (x < minX)
                            {
                                minX = x;
                            }

                            if (x > maxX)
                            {
                                maxX = x;
                            }

                            if (y < minY)
                            {
                                minY = y;
                            }

                            maxY = y;
                        }
                    }
                }
            }

            return maxX < 0 ? Rectangle.Empty : new Rectangle(minX, minY, maxX - minX + 1, maxY - minY + 1);
        }
        finally
        {
            bmp.UnlockBits(data);
        }
    }

    private static string ToDataUrl(Bitmap bmp)
    {
        using MemoryStream ms = new();
        bmp.Save(ms, ImageFormat.Png);
        return "data:image/png;base64," + Convert.ToBase64String(ms.ToArray());
    }

    // ---------- 光标文件解码（.cur / .ico / .ani 首帧） ----------

    private static Bitmap DecodeCursor(string path)
    {
        byte[] buf;
        try
        {
            buf = File.ReadAllBytes(path);
        }
        catch
        {
            return null;
        }

        if (buf.Length > 12 && buf[0] == 'R' && buf[1] == 'I' && buf[2] == 'F' && buf[3] == 'F')
        {
            int icon = FindAniFirstIcon(buf);
            if (icon < 0)
            {
                return null;
            }

            return DecodeIco(buf, icon, buf.Length);
        }

        return DecodeIco(buf, 0, buf.Length);
    }

    /// <summary>ANI 里找第一个 icon chunk（内容是完整 ICO/CUR）。返回其数据起点。</summary>
    private static int FindAniFirstIcon(byte[] buf)
    {
        int pos = 12;
        while (pos + 8 <= buf.Length)
        {
            string id = Encoding.ASCII.GetString(buf, pos, 4);
            int len = BitConverter.ToInt32(buf, pos + 4);
            if (len < 0 || pos + 8 + len > buf.Length)
            {
                break;
            }

            int body = pos + 8;
            if (id == "icon")
            {
                return body;
            }

            if (id == "LIST")
            {
                int inner = body + 4;
                while (inner + 8 <= pos + 8 + len)
                {
                    string sub = Encoding.ASCII.GetString(buf, inner, 4);
                    int subLen = BitConverter.ToInt32(buf, inner + 4);
                    if (subLen < 0 || inner + 8 + subLen > buf.Length)
                    {
                        break;
                    }

                    if (sub == "icon")
                    {
                        return inner + 8;
                    }

                    inner += 8 + subLen + (subLen & 1);
                }
            }

            pos = body + len + (len & 1);
        }

        return -1;
    }

    private static Bitmap DecodeIco(byte[] buf, int baseOff, int limit)
    {
        try
        {
            int count = BitConverter.ToUInt16(buf, baseOff + 4);
            int bestW = -1, bestOff = -1, bestSize = 0;
            for (int i = 0; i < count; i++)
            {
                int entry = baseOff + 6 + (i * 16);
                if (entry + 16 > limit)
                {
                    break;
                }

                int w = buf[entry] == 0 ? 256 : buf[entry];
                int size = BitConverter.ToInt32(buf, entry + 8);
                int off = BitConverter.ToInt32(buf, entry + 12);
                if (w > bestW && size > 0 && baseOff + off + size <= limit)
                {
                    bestW = w;
                    bestOff = baseOff + off;
                    bestSize = size;
                }
            }

            if (bestOff < 0)
            {
                return null;
            }

            Bitmap decoded = DecodeDib(buf, bestOff, bestSize);
            if (decoded != null)
            {
                return decoded;
            }
        }
        catch
        {
        }

        // 兜底：交给 System.Drawing（老式 1/4bpp 光标，可能丢 alpha 但至少能看出形状）
        try
        {
            using Icon icon = new(new MemoryStream(buf, baseOff, Math.Max(1, limit - baseOff)), 256, 256);
            using Bitmap tmp = icon.ToBitmap();
            return new Bitmap(tmp);
        }
        catch
        {
            return null;
        }
    }

    private static Bitmap DecodeDib(byte[] buf, int off, int size)
    {
        int headerSize = BitConverter.ToInt32(buf, off);
        if (headerSize < 40)
        {
            return null;
        }

        int w = BitConverter.ToInt32(buf, off + 4);
        int h2 = BitConverter.ToInt32(buf, off + 8);
        int bpp = BitConverter.ToUInt16(buf, off + 14);
        int compression = BitConverter.ToInt32(buf, off + 16);
        int clrUsed = BitConverter.ToInt32(buf, off + 32);
        if (w <= 0 || h2 <= 0 || compression != 0 || (bpp != 32 && bpp != 24 && bpp != 8 && bpp != 4 && bpp != 1))
        {
            return null;
        }

        int h = h2 / 2;
        int palette = bpp <= 8 ? (clrUsed > 0 ? clrUsed : 1 << bpp) : 0;
        int xorOff = off + headerSize + (palette * 4);
        int stride = ((w * bpp) + 31) / 32 * 4;
        int andStride = ((w + 31) / 32) * 4;
        int andOff = xorOff + (stride * h);
        if (xorOff + (stride * h) > off + size)
        {
            return null;
        }

        Bitmap bmp = new(w, h, PixelFormat.Format32bppArgb);
        BitmapData data = bmp.LockBits(new Rectangle(0, 0, w, h), ImageLockMode.WriteOnly, PixelFormat.Format32bppArgb);
        try
        {
            unsafe
            {
                byte* dst0 = (byte*)data.Scan0;
                for (int y = 0; y < h; y++)
                {
                    byte* dst = dst0 + (y * data.Stride);
                    int srcRow = xorOff + ((h - 1 - y) * stride);   // DIB 自下而上
                    int andRow = andOff + ((h - 1 - y) * andStride);
                    for (int x = 0; x < w; x++)
                    {
                        byte b, g, r, a = 255;
                        if (bpp == 32)
                        {
                            int p = srcRow + (x * 4);
                            b = buf[p];
                            g = buf[p + 1];
                            r = buf[p + 2];
                            a = buf[p + 3];
                        }
                        else if (bpp == 24)
                        {
                            int p = srcRow + (x * 3);
                            b = buf[p];
                            g = buf[p + 1];
                            r = buf[p + 2];
                        }
                        else
                        {
                            // 调色板紧跟在 BITMAPINFOHEADER 之后，不是紧跟在像素数据之后
                            int p = off + headerSize + (IndexAt(buf, srcRow, x, bpp) * 4);
                            b = buf[p];
                            g = buf[p + 1];
                            r = buf[p + 2];
                        }

                        bool masked = (buf[andRow + (x >> 3)] & (0x80 >> (x & 7))) != 0;
                        if (masked)
                        {
                            a = 0;
                        }

                        int o = x * 4;
                        dst[o] = b;
                        dst[o + 1] = g;
                        dst[o + 2] = r;
                        dst[o + 3] = a;
                    }
                }
            }
        }
        catch
        {
            bmp.Dispose();
            return null;
        }
        finally
        {
            bmp.UnlockBits(data);
        }

        return bmp;
    }

    private static int IndexAt(byte[] buf, int rowStart, int x, int bpp) => bpp switch
    {
        8 => buf[rowStart + x],
        4 => (buf[rowStart + (x / 2)] >> ((x % 2 == 0) ? 4 : 0)) & 0x0F,
        _ => (buf[rowStart + (x / 8)] >> (7 - (x % 8))) & 0x01,
    };
}