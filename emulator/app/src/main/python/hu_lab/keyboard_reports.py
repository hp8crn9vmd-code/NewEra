"""Optional AOAv2 HID keyboard, independent of the CarLife bulk stream.

Only the already owned USB accessory is used. No ADB, firmware changes, remote
clipboard reads, or invented CarLife text messages. Clipboard paste is typing
host text into the focused Android field, not clipboard synchronization.

Wire specification: https://source.android.com/docs/core/interaction/accessories/aoa2
Android implementation details (ID bounds and GET_PROTOCOL side effects):
https://android.googlesource.com/kernel/common/+/refs/heads/android15-6.6/drivers/usb/gadget/function/android_f_accessory.c
Layout assumption: Android Generic.kcm, the US physical keyboard. Select that layout
on Android and turn Caps Lock off. ASCII only; layout switching and arbitrary
Unicode are deliberately not guessed.
"""
MAX_TEXT_LENGTH = 4096
SHIFT = 0x02
CTRL = 0x01
ALT = 0x04
RELEASE_REPORT = bytes(8)
# HID Generic Desktop / Keyboard: modifiers, reserved byte, six usage slots.
# Input only: no LED output endpoint is requested from the Android accessory.
KEYBOARD_REPORT_DESCRIPTOR = bytes.fromhex(
    '05010906a101050719e029e715002501750195088102'
    '95017508810195067508150025650507190029658100c0')


class KeyboardInputError(RuntimeError):
    pass


def key_report(usage, modifiers=0):
    if type(usage) is not int or not 4 <= usage <= 0x65:
        raise KeyboardInputError('Unsupported HID keyboard usage')
    if type(modifiers) is not int or not 0 <= modifiers <= 0xff:
        raise KeyboardInputError('Invalid HID keyboard modifiers')
    return bytes((modifiers, 0, usage, 0, 0, 0, 0, 0))


def _layout(layout):
    if layout != 'us':
        raise KeyboardInputError('Only the US physical keyboard layout is supported')
    result = {' ': (0x2c, 0), '\n': (0x28, 0), '\t': (0x2b, 0)}
    for digit, usage in zip('1234567890', range(0x1e, 0x28)):
        result[digit] = usage, 0
    for n, char in enumerate('abcdefghijklmnopqrstuvwxyz', 4):
        result[char] = n, 0
        result[char.upper()] = n, SHIFT
    for n, char in enumerate('!@#$%^&*()'):
        result[char] = 0x1e + n, SHIFT
    for usage, plain, shifted in (
            (0x2d, '-', '_'), (0x2e, '=', '+'), (0x2f, '[', '{'),
            (0x30, ']', '}'), (0x31, '\\', '|'), (0x33, ';', ':'),
            (0x34, "'", '"'), (0x35, '`', '~'), (0x36, ',', '<'),
            (0x37, '.', '>'), (0x38, '/', '?')):
        result[plain] = usage, 0
        result[shifted] = usage, SHIFT
    return result


def text_reports(text, layout='us'):
    """Validate the complete batch before producing any USB input.

    Windows CRLF is one Enter; lone CR is also a line break. Unsupported code
    points are errors, never omitted/replaced. Error messages do not expose text.
    """
    if not isinstance(text, str):
        raise KeyboardInputError('Text must be a string')
    if len(text) > MAX_TEXT_LENGTH:
        raise KeyboardInputError(f'Text is limited to {MAX_TEXT_LENGTH} characters')
    mapping = _layout(layout)
    reports = []
    for index, char in enumerate(text.replace('\r\n', '\n').replace('\r', '\n')):
        if char not in mapping:
            raise KeyboardInputError(
                f'Character at position {index + 1} is unavailable in layout {layout}; nothing was queued')
        reports.append(key_report(*mapping[char]))
    return tuple(reports)


def packed_reports(text, layout):
    return b"".join(text_reports(text, layout))
