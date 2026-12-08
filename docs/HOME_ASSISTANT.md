# Home Assistant edition

This fork adds an optional, native Home Assistant control row to CleanYourTV.
It uses the TV remote and Android views: no WebView, external dashboard or cloud relay.
The upstream launcher, themes and Home-key safeguards remain in place.

The row is hidden until you import your own configuration. No household, server,
entity, remote command or credential is preconfigured.

## Set up

1. Build the launcher from this fork using the commands below.
2. Copy [home-assistant.example.json](home-assistant.example.json) to a private file
   called `home-assistant.json` outside the repository. Replace the server, token,
   entity IDs and names with your own. The example uses fictional entities.
3. Open the launcher's **Home Assistant** settings and import that JSON file using
   Android's document picker. Some TV firmware does not include a document picker;
   use the ADB import below in that case.
4. Return to Home. The row follows the order of the `entities` array. Use the same
   settings page to disable the connection without deleting it, or remove it.

The file is limited to 32 KiB and 16 configured controls, including conditional
groups. Invalid imports leave the previous configuration intact. The optional
`weather_entity` selects the weather source; `sun.sun` provides day/night context.

Get a long-lived access token from your own Home Assistant profile. Use a dedicated
non-administrator account when its permissions cover the controls you need. The
entity list limits what this launcher exposes; it does not narrow the server-side
permissions of the token. Keep the token and the import file private.

HTTPS uses Android's normal certificate validation. HTTP is accepted only with a
literal private or loopback IPv4 address. HTTP hostnames, public IPv4 addresses,
URL credentials and redirects are rejected. No TLS verification bypass is provided.

## Use the remote

| Control | Press OK | Hold OK |
|---|---|---|
| Light | Toggle | Supported brightness, colour, white temperature and effects |
| Cover | Open when closed, close when open, stop while moving | Open, stop, close and supported position control |
| Switch | Turn on/off; optional confirmation before off | Available switch controls |
| Media player | Open supported power controls; turning off requires confirmation | The same power controls |
| Remote | Send the configured default command once | Choose one of your saved commands |

Left and right wrap between the first and last visible controls. Longer rows scroll
horizontally. Up returns to the header; down returns to applications. The help line
has a small gap below the controls so it stays readable.

Controls are based on the capabilities reported by Home Assistant. Unavailable
entities cannot send commands. Media players offer power controls only, not playback
or volume controls. For a light that should offer static colours only, set
`effects_enabled` to `false`. Set `toggle_only` to `true` to hide the long-press
controls while keeping the normal OK action for a light, switch, cover or remote.
Media players require their power dialog, so `toggle_only: true` is rejected for
that domain. These settings do not alter the entity or remove capabilities from
Home Assistant itself.

WLED effects come from the entity's current `effect_list`; they are not hardcoded.
The effect picker marks the current effect. No extra WLED connection is required.

## Configure a control

Every entry has an `id` and a display `name`. These optional fields customize it:

| Field | Default | Meaning |
|---|---|---|
| `icon` | `auto` | Select a bundled icon; `auto` chooses by entity domain |
| `confirm_off` | `false` | Ask before turning a light or switch off; media players always confirm |
| `toggle_only` | `false` | Hide advanced controls for lights, switches, covers and remotes |
| `effects_enabled` | `true` | Allow supported light effects |
| `visible_when` | Always visible | Show this control only when every listed condition matches |

Supported icons: `auto`, `mdi:power`, `mdi:light-recessed`, `mdi:outdoor-lamp`,
`mdi:led-strip-variant`, `mdi:lightbulb-group`, `mdi:blinds`, `mdi:window-shutter`,
`mdi:desktop-tower-monitor`, `mdi:television-ambient-light`, and `mdi:soundbar`.
Icons are bundled vectors, with no remote image requests.

Conditional groups are ordinary Home Assistant light entities; the same visibility
rules also work on the other supported control domains. Each of the 1–8 conditions
has an `entity_id` and exactly one of `state` or `state_not`. Every condition must
refer to another configured, unconditional control: self-references and nested
conditional dependencies are rejected. Comparisons use literal Home Assistant
states, so `state_not: on` also matches `unknown` or `unavailable`; use `state: off`
if an explicitly off state is required. A missing record never matches.

No discovery or full-state download is needed. All matching controls can be visible,
in configuration order; groups do not replace their individual controls. Group
membership and behaviour remain defined in Home Assistant.

For `remote.*`, provide `device`, `default_command`, and 1–64 unique `commands`.
The default must be present in that list. Each command has a saved `command` name,
a display `label`, and an optional `confirm: true`; confirmation defaults to false
regardless of the command's name, including names such as `reset`.
Names must match commands already learned by the remote integration. Raw IR codes
are not accepted. The launcher sends one command with `num_repeats: 1` and does not
retry power toggles. The remote entity's availability is not presented as the
power state of the equipment it controls.

## Import over ADB

Use the TV and ADB authorization you already trust. These commands assume the
default application ID. If you use `launcherApplicationId`, substitute it in the
provider URI.

```sh
adb push home-assistant.json /data/local/tmp/smarthome-config.json
adb shell chmod 600 /data/local/tmp/smarthome-config.json
adb shell 'content write --user 0 --uri content://com.gathin.tvhome.smarthome.config/config.json < /data/local/tmp/smarthome-config.json'
adb shell rm -f /data/local/tmp/smarthome-config.json
```

The write-only provider requires Android's `WRITE_SECURE_SETTINGS` permission. It
imports into private app storage and removes its staging file. The token is not
passed as a command-line argument, shown in settings or logged. Android backup is
disabled for the application. Remove the local import file when you no longer need it.

## Build and update

Use JDK 17 or newer, Android SDK platform 34 and build-tools 34.0.0:

```sh
cd launcher
./gradlew --no-daemon testReleaseUnitTest lintRelease assembleRelease
```

CI runs the same checks and keeps this fork's release APK below 576 KiB. The
upstream 512 KiB gate is unchanged in the upstream project; this fork allows the
small additional native panel and bundled icons. No runtime library was added.

The default package remains `com.gathin.tvhome` to preserve the original Home guard
and tooling. A locally built APK needs the same signing key as an existing install
to update it. Keep your own signing material outside Git. This repository does not
contain somebody else's signing key, APK, Home Assistant connection or ADB key.
Do not uninstall or force-stop a working launcher to get around a signing mismatch;
keep a working stock Home available and follow the upstream installation safeguards.

The Home Assistant extension adds network access, unlike the upstream reference
launcher. It queries only explicitly configured entities while Home is visible:
one completed polling cycle about every ten seconds; weather about every five
minutes. Leaving Home cancels requests. Responses, timeouts and configuration sizes
are bounded. There is no background polling service or automatic device action on
launch/import.

## Project status and credits

This is a community fork, not an official Home Assistant or Google TV application.
The original launcher is [CleanYourTV by Gathin and contributors](https://github.com/Gathin23/cleanyourtv).
Its MIT license remains in [LICENSE](../LICENSE). The weather artwork is original;
bundled Material Design Icons retain their [attribution](../launcher/MDI-ATTRIBUTION.txt)
and [license](../launcher/MDI-LICENSE.txt).

The household-specific precursor was exercised on an Android TV. The generalized
configuration and import flow must be tested separately on each target firmware;
passing unit tests does not establish support for every TV or remote integration.
