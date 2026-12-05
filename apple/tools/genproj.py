#!/usr/bin/env python3
# Rigenera HorizonWorkspace.xcodeproj (4 target, cartelle sincronizzate). Uso: python3 tools/genproj.py HorizonWorkspace.xcodeproj
import os, sys
out = sys.argv[1]
n = [0]
def oid():
    n[0] += 1
    return "5A570000%016X" % n[0]

objs = []   # (section, id, body, comment)
def add(section, body, comment=""):
    i = oid(); objs.append((section, i, body, comment)); return i

proj_id = oid()
# file references
base_xc = add("PBXFileReference", '{isa = PBXFileReference; lastKnownFileType = text.xcconfig; path = Base.xcconfig; sourceTree = "<group>"; }', "Base.xcconfig")
cfg_files = {}
for f in ["iOS-Info.plist","Watch-Info.plist","Widgets-Info.plist","WatchWidgets-Info.plist"]:
    cfg_files[f] = add("PBXFileReference", '{isa = PBXFileReference; lastKnownFileType = text.plist.xml; path = %s; sourceTree = "<group>"; }' % f, f)
ent = add("PBXFileReference", '{isa = PBXFileReference; lastKnownFileType = text.plist.entitlements; path = AppGroup.entitlements; sourceTree = "<group>"; }', "AppGroup.entitlements")
prod = {}
for name, typ in [("HorizonWorkspace.app","wrapper.application"),("HorizonWorkspaceWidgets.appex",'"wrapper.app-extension"'),
                  ("HorizonWorkspaceWatch.app","wrapper.application"),("HorizonWorkspaceWatchWidgets.appex",'"wrapper.app-extension"')]:
    prod[name] = add("PBXFileReference", '{isa = PBXFileReference; explicitFileType = %s; includeInIndex = 0; path = %s; sourceTree = BUILT_PRODUCTS_DIR; }' % (typ, name), name)
sync = {}
for d in ["Shared","iOS","iOSWidgets","Watch","WatchWidgets"]:
    sync[d] = add("PBXFileSystemSynchronizedRootGroup", '{isa = PBXFileSystemSynchronizedRootGroup; path = %s; sourceTree = "<group>"; }' % d, d)
# groups
cfg_group = add("PBXGroup", '{isa = PBXGroup; children = (%s); path = Config; sourceTree = "<group>"; }' % ", ".join([base_xc, ent] + list(cfg_files.values())), "Config")
prod_group = add("PBXGroup", '{isa = PBXGroup; children = (%s); name = Products; sourceTree = "<group>"; }' % ", ".join(prod.values()), "Products")
main_group = add("PBXGroup", '{isa = PBXGroup; children = (%s); sourceTree = "<group>"; }' % ", ".join(list(sync.values()) + [cfg_group, prod_group]))

common = {
    "SWIFT_VERSION": "5.0", "CURRENT_PROJECT_VERSION": "1", "MARKETING_VERSION": "0.1.0",
    "GENERATE_INFOPLIST_FILE": "YES", "CODE_SIGN_STYLE": "Automatic", "CODE_SIGN_ENTITLEMENTS": "Config/AppGroup.entitlements",
    "SWIFT_EMIT_LOC_STRINGS": "YES", "ENABLE_PREVIEWS": "YES", "INFOPLIST_KEY_CFBundleDisplayName": '"Horizon Workspace"',
}
targets = [
 dict(name="HorizonWorkspace", product="HorizonWorkspace.app", ptype="com.apple.product-type.application",
      sync=["Shared","iOS"], settings=dict(SDKROOT="iphoneos", IPHONEOS_DEPLOYMENT_TARGET="17.0", TARGETED_DEVICE_FAMILY='"1,2"',
        PRODUCT_BUNDLE_IDENTIFIER='"$(HZ_BUNDLE_PREFIX)"', INFOPLIST_FILE='"Config/iOS-Info.plist"',
        ASSETCATALOG_COMPILER_APPICON_NAME="AppIcon", ASSETCATALOG_COMPILER_GLOBAL_ACCENT_COLOR_NAME="AccentColor",
        INFOPLIST_KEY_NSLocalNetworkUsageDescription='"Horizon Workspace cerca i PC con Horizon OS nella tua rete Wi-Fi e li comanda."',
        INFOPLIST_KEY_UIApplicationSceneManifest_Generation="YES", INFOPLIST_KEY_UILaunchScreen_Generation="YES",
        INFOPLIST_KEY_UIApplicationSupportsIndirectInputEvents="YES",
        LD_RUNPATH_SEARCH_PATHS='"$(inherited) @executable_path/Frameworks"', SUPPORTED_PLATFORMS='"iphoneos iphonesimulator"',
        SUPPORTS_MACCATALYST="NO", PRODUCT_NAME='"$(TARGET_NAME)"'),
      embed=[("Embed Foundation Extensions", 13, '""', "HorizonWorkspaceWidgets"), ("Embed Watch Content", 16, '"$(CONTENTS_FOLDER_PATH)/Watch"', "HorizonWorkspaceWatch")]),
 dict(name="HorizonWorkspaceWidgets", product="HorizonWorkspaceWidgets.appex", ptype="com.apple.product-type.app-extension",
      sync=["Shared","iOSWidgets"], settings=dict(SDKROOT="iphoneos", IPHONEOS_DEPLOYMENT_TARGET="17.0", TARGETED_DEVICE_FAMILY='"1,2"',
        PRODUCT_BUNDLE_IDENTIFIER='"$(HZ_BUNDLE_PREFIX).widgets"', INFOPLIST_FILE='"Config/Widgets-Info.plist"', SKIP_INSTALL="YES",
        LD_RUNPATH_SEARCH_PATHS='"$(inherited) @executable_path/Frameworks @executable_path/../../Frameworks"',
        SUPPORTED_PLATFORMS='"iphoneos iphonesimulator"', PRODUCT_NAME='"$(TARGET_NAME)"'), embed=[]),
 dict(name="HorizonWorkspaceWatch", product="HorizonWorkspaceWatch.app", ptype="com.apple.product-type.application",
      sync=["Shared","Watch"], settings=dict(SDKROOT="watchos", WATCHOS_DEPLOYMENT_TARGET="10.0", TARGETED_DEVICE_FAMILY="4",
        PRODUCT_BUNDLE_IDENTIFIER='"$(HZ_BUNDLE_PREFIX).watchkitapp"', INFOPLIST_FILE='"Config/Watch-Info.plist"', SKIP_INSTALL="YES",
        ASSETCATALOG_COMPILER_APPICON_NAME="AppIcon", ASSETCATALOG_COMPILER_GLOBAL_ACCENT_COLOR_NAME="AccentColor",
        INFOPLIST_KEY_WKCompanionAppBundleIdentifier='"$(HZ_BUNDLE_PREFIX)"', INFOPLIST_KEY_WKRunsIndependentlyOfCompanionApp="NO",
        LD_RUNPATH_SEARCH_PATHS='"$(inherited) @executable_path/Frameworks"', SUPPORTED_PLATFORMS='"watchos watchsimulator"',
        PRODUCT_NAME='"$(TARGET_NAME)"'),
      embed=[("Embed Foundation Extensions", 13, '""', "HorizonWorkspaceWatchWidgets")]),
 dict(name="HorizonWorkspaceWatchWidgets", product="HorizonWorkspaceWatchWidgets.appex", ptype="com.apple.product-type.app-extension",
      sync=["Shared","WatchWidgets"], settings=dict(SDKROOT="watchos", WATCHOS_DEPLOYMENT_TARGET="10.0", TARGETED_DEVICE_FAMILY="4",
        PRODUCT_BUNDLE_IDENTIFIER='"$(HZ_BUNDLE_PREFIX).watchkitapp.widgets"', INFOPLIST_FILE='"Config/WatchWidgets-Info.plist"', SKIP_INSTALL="YES",
        LD_RUNPATH_SEARCH_PATHS='"$(inherited) @executable_path/Frameworks @executable_path/../../Frameworks"',
        SUPPORTED_PLATFORMS='"watchos watchsimulator"', PRODUCT_NAME='"$(TARGET_NAME)"'), embed=[]),
]
tid = {t["name"]: oid() for t in targets}
def bs(settings, debug):
    s = dict(common); s.update(settings)
    if debug: s.update(SWIFT_ACTIVE_COMPILATION_CONDITIONS='"DEBUG $(inherited)"', SWIFT_OPTIMIZATION_LEVEL='"-Onone"')
    s['"CODE_SIGN_IDENTITY[sdk=iphonesimulator*]"'] = '"-"'
    s['"CODE_SIGN_IDENTITY[sdk=watchsimulator*]"'] = '"-"'
    return "{ " + " ".join(f"{k} = {v};" for k, v in sorted(s.items())) + " }"
for t in targets:
    cl = []
    for nm, dbg in (("Debug", True), ("Release", False)):
        cl.append(add("XCBuildConfiguration", '{isa = XCBuildConfiguration; buildSettings = %s; name = %s; }' % (bs(t["settings"], dbg), nm), nm))
    t["cfglist"] = add("XCConfigurationList", '{isa = XCConfigurationList; buildConfigurations = (%s); defaultConfigurationIsVisible = 0; defaultConfigurationName = Release; }' % ", ".join(cl))
    t["phases"] = [add("PBXSourcesBuildPhase", '{isa = PBXSourcesBuildPhase; buildActionMask = 2147483647; files = (); runOnlyForDeploymentPostprocessing = 0; }', "Sources"),
                   add("PBXFrameworksBuildPhase", '{isa = PBXFrameworksBuildPhase; buildActionMask = 2147483647; files = (); runOnlyForDeploymentPostprocessing = 0; }', "Frameworks"),
                   add("PBXResourcesBuildPhase", '{isa = PBXResourcesBuildPhase; buildActionMask = 2147483647; files = (); runOnlyForDeploymentPostprocessing = 0; }', "Resources")]
    t["deps"] = []
    for (ename, spec, path, child) in t["embed"]:
        c = next(x for x in targets if x["name"] == child)
        bf = add("PBXBuildFile", '{isa = PBXBuildFile; fileRef = %s; settings = {ATTRIBUTES = (RemoveHeadersOnCopy, ); }; }' % prod[c["product"]], c["product"])
        t["phases"].append(add("PBXCopyFilesBuildPhase", '{isa = PBXCopyFilesBuildPhase; buildActionMask = 2147483647; dstPath = %s; dstSubfolderSpec = %d; files = (%s); name = "%s"; runOnlyForDeploymentPostprocessing = 0; }' % (path, spec, bf, ename), ename))
        proxy = add("PBXContainerItemProxy", '{isa = PBXContainerItemProxy; containerPortal = %s; proxyType = 1; remoteGlobalIDString = %s; remoteInfo = %s; }' % (proj_id, tid[child], child))
        t["deps"].append(add("PBXTargetDependency", '{isa = PBXTargetDependency; target = %s; targetProxy = %s; }' % (tid[child], proxy)))
for t in targets:
    objs.append(("PBXNativeTarget", tid[t["name"]], '{isa = PBXNativeTarget; buildConfigurationList = %s; buildPhases = (%s); buildRules = (); dependencies = (%s); fileSystemSynchronizedGroups = (%s); name = %s; productName = %s; productReference = %s; productType = "%s"; }' % (
        t["cfglist"], ", ".join(t["phases"]), ", ".join(t["deps"]), ", ".join(sync[s] for s in t["sync"]), t["name"], t["name"], prod[t["product"]], t["ptype"]), t["name"]))
pcl = []
for nm, dbg in (("Debug", True), ("Release", False)):
    extra = 'ONLY_ACTIVE_ARCH = YES; DEBUG_INFORMATION_FORMAT = dwarf; ENABLE_TESTABILITY = YES;' if dbg else 'DEBUG_INFORMATION_FORMAT = "dwarf-with-dsym"; SWIFT_COMPILATION_MODE = wholemodule; VALIDATE_PRODUCT = YES;'
    pcl.append(add("XCBuildConfiguration", '{isa = XCBuildConfiguration; baseConfigurationReference = %s; buildSettings = { ALWAYS_SEARCH_USER_PATHS = NO; CLANG_ENABLE_MODULES = YES; CLANG_ENABLE_OBJC_ARC = YES; ENABLE_STRICT_OBJC_MSGSEND = YES; ENABLE_USER_SCRIPT_SANDBOXING = YES; GCC_NO_COMMON_BLOCKS = YES; LOCALIZATION_PREFERS_STRING_CATALOGS = YES; %s }; name = %s; }' % (base_xc, extra, nm), nm))
proj_cfg = add("XCConfigurationList", '{isa = XCConfigurationList; buildConfigurations = (%s); defaultConfigurationIsVisible = 0; defaultConfigurationName = Release; }' % ", ".join(pcl))
objs.append(("PBXProject", proj_id, '{isa = PBXProject; attributes = {BuildIndependentTargetsInParallel = 1; LastSwiftUpdateCheck = 2700; LastUpgradeCheck = 2700; }; buildConfigurationList = %s; developmentRegion = it; hasScannedForEncodings = 0; knownRegions = (it, en, Base, ); mainGroup = %s; minimizedProjectReferenceProxies = 1; preferredProjectObjectVersion = 77; productRefGroup = %s; projectDirPath = ""; projectRoot = ""; targets = (%s); }' % (proj_cfg, main_group, prod_group, ", ".join(tid[t["name"]] for t in targets)), "Project object"))

sections = {}
for sec, i, body, c in objs:
    sections.setdefault(sec, []).append((i, body, c))
lines = ["// !$*UTF8*$!", "{", "\tarchiveVersion = 1;", "\tclasses = {", "\t};", "\tobjectVersion = 77;", "\tobjects = {", ""]
for sec in sorted(sections):
    lines.append(f"/* Begin {sec} section */")
    for i, body, c in sections[sec]:
        lines.append(f"\t\t{i}{' /* ' + c + ' */' if c else ''} = {body};")
    lines.append(f"/* End {sec} section */\n")
lines += ["\t};", f"\trootObject = {proj_id} /* Project object */;", "}", ""]
os.makedirs(out, exist_ok=True)
open(os.path.join(out, "project.pbxproj"), "w").write("\n".join(lines))

# schemi condivisi
sd = os.path.join(out, "xcshareddata", "xcschemes"); os.makedirs(sd, exist_ok=True)
def scheme(name, target, product, extra_entries=""):
    ref = f'<BuildableReference BuildableIdentifier = "primary" BlueprintIdentifier = "{tid[target]}" BuildableName = "{product}" BlueprintName = "{target}" ReferencedContainer = "container:HorizonWorkspace.xcodeproj"></BuildableReference>'
    return f'''<?xml version="1.0" encoding="UTF-8"?>
<Scheme LastUpgradeVersion = "2700" version = "1.7">
   <BuildAction parallelizeBuildables = "YES" buildImplicitDependencies = "YES">
      <BuildActionEntries>
         <BuildActionEntry buildForTesting = "YES" buildForRunning = "YES" buildForProfiling = "YES" buildForArchiving = "YES" buildForAnalyzing = "YES">
            {ref}
         </BuildActionEntry>
      </BuildActionEntries>
   </BuildAction>
   <TestAction buildConfiguration = "Debug" selectedDebuggerIdentifier = "Xcode.DebuggerFoundation.Debugger.LLDB" selectedLauncherIdentifier = "Xcode.DebuggerFoundation.Launcher.LLDB" shouldUseLaunchSchemeArgsEnv = "YES"></TestAction>
   <LaunchAction buildConfiguration = "Debug" selectedDebuggerIdentifier = "Xcode.DebuggerFoundation.Debugger.LLDB" selectedLauncherIdentifier = "Xcode.DebuggerFoundation.Launcher.LLDB" launchStyle = "0" useCustomWorkingDirectory = "NO" ignoresPersistentStateOnLaunch = "NO" debugDocumentVersioning = "YES" debugServiceExtension = "internal" allowLocationSimulation = "YES">
      <BuildableProductRunnable runnableDebuggingMode = "0">
         {ref}
      </BuildableProductRunnable>
   </LaunchAction>
   <ProfileAction buildConfiguration = "Release" shouldUseLaunchSchemeArgsEnv = "YES" savedToolIdentifier = "" useCustomWorkingDirectory = "NO" debugDocumentVersioning = "YES">
      <BuildableProductRunnable runnableDebuggingMode = "0">
         {ref}
      </BuildableProductRunnable>
   </ProfileAction>
   <AnalyzeAction buildConfiguration = "Debug"></AnalyzeAction>
   <ArchiveAction buildConfiguration = "Release" revealArchiveInOrganizer = "YES"></ArchiveAction>
</Scheme>
'''
open(os.path.join(sd, "HorizonWorkspace.xcscheme"), "w").write(scheme("HorizonWorkspace", "HorizonWorkspace", "HorizonWorkspace.app"))
open(os.path.join(sd, "HorizonWorkspaceWatch.xcscheme"), "w").write(scheme("HorizonWorkspaceWatch", "HorizonWorkspaceWatch", "HorizonWorkspaceWatch.app"))
open(os.path.join(sd, "HorizonWorkspaceWidgets.xcscheme"), "w").write(scheme("HorizonWorkspaceWidgets", "HorizonWorkspaceWidgets", "HorizonWorkspaceWidgets.appex"))
open(os.path.join(sd, "HorizonWorkspaceWatchWidgets.xcscheme"), "w").write(scheme("HorizonWorkspaceWatchWidgets", "HorizonWorkspaceWatchWidgets", "HorizonWorkspaceWatchWidgets.appex"))
print("ok")
