// 仅用于本机补丁式编译（dist/build），不进仓库源码树：
// 原生 PowerToys.GPOWrapper.dll 是 WinRT 组件，csc 无法直接引用。
// 这里用行为一致的 C# 读注册表实现替代，GPO 值名从原 dll 的 UTF-16
// 字符串提取（SOFTWARE\Policies\PowerToys），语义与上游一致：
// DWORD 0=Disabled、1=Enabled、缺省/其他=NotConfigured。
using Microsoft.Win32;

namespace PowerToys.GPOWrapper
{
    public enum GpoRuleConfigured
    {
        Disabled = 0,
        Enabled = 1,
        NotConfigured = 2,
    }

    public static class GPOWrapper
    {
        private const string PoliciesKey = "SOFTWARE\\Policies\\PowerToys";

        private static object ReadPolicy(string valueName)
        {
            try
            {
                using (RegistryKey key = Registry.LocalMachine.OpenSubKey(PoliciesKey))
                {
                    return key?.GetValue(valueName);
                }
            }
            catch
            {
                return null;
            }
        }

        private static GpoRuleConfigured GetConfiguredValue(string valueName)
        {
            object value = ReadPolicy(valueName);
            if (value is int data)
            {
                if (data == 0)
                {
                    return GpoRuleConfigured.Disabled;
                }

                if (data == 1)
                {
                    return GpoRuleConfigured.Enabled;
                }
            }

            return GpoRuleConfigured.NotConfigured;
        }

        public static GpoRuleConfigured GetConfiguredMouseWithoutBordersEnabledValue()
        {
            return GetConfiguredValue("ConfigureEnabledUtilityMouseWithoutBorders");
        }

        public static GpoRuleConfigured GetConfiguredMwbAllowServiceModeValue()
        {
            return GetConfiguredValue("MwbAllowServiceMode");
        }

        public static GpoRuleConfigured GetConfiguredMwbClipboardSharingEnabledValue()
        {
            return GetConfiguredValue("MwbClipboardSharingEnabled");
        }

        public static GpoRuleConfigured GetConfiguredMwbFileTransferEnabledValue()
        {
            return GetConfiguredValue("MwbFileTransferEnabled");
        }

        public static GpoRuleConfigured GetConfiguredMwbDisallowBlockingScreensaverValue()
        {
            return GetConfiguredValue("MwbDisallowBlockingScreensaver");
        }

        public static GpoRuleConfigured GetConfiguredMwbValidateRemoteIpValue()
        {
            return GetConfiguredValue("MwbValidateRemoteIp");
        }

        public static GpoRuleConfigured GetConfiguredMwbSameSubnetOnlyValue()
        {
            return GetConfiguredValue("MwbSameSubnetOnly");
        }

        public static GpoRuleConfigured GetConfiguredMwbDisableUserDefinedIpMappingRulesValue()
        {
            return GetConfiguredValue("MwbDisableUserDefinedIpMappingRules");
        }

        public static GpoRuleConfigured GetConfiguredMwbUseOriginalUserInterfaceValue()
        {
            return GetConfiguredValue("MwbUseOriginalUserInterface");
        }

        public static string GetConfiguredMwbPolicyDefinedIpMappingRules()
        {
            object value = ReadPolicy("MwbPolicyDefinedIpMappingRules");
            return value as string ?? string.Empty;
        }
    }
}
