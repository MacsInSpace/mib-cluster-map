#!/bin/bash
# Check that every stock class, method and field MediaText reaches through
# reflection is in a converted stock lsd.jar of MHI2_ER_AU57x_K3663 (MU1425;
# lsd.jxe 44688282 bytes). tools/WheelZoomCheck.java covers the references
# in the bytecode; names passed to reflection are only strings to it.
#
#   tests/mediatext_check.sh /path/to/MU1425-lsd.jar
#
# The lsd.jar is a Volkswagen/Harman file: keep it out of the repository.
set -euo pipefail
[ $# -eq 1 ] && [ -r "$1" ] || { echo "usage: $0 <stock lsd.jar>"; exit 2; }
LSD=$1
fail=0
has() # class, then a fixed string javap -p prints for the member
{
    if javap -p -cp "$LSD" "$1" 2>/dev/null | grep -F -- "$2" >/dev/null; then
        echo "ok    $1: $2"
    else
        echo "FAIL  $1: $2"; fail=1
    fi
}
V=de.audi.tghu.hmi.view
C=$V.combi.ddp2
has de.audi.tghu.navi.app.Navigation 'public static de.audi.atip.base.IFrameworkAccess getFramework()'
has de.audi.atip.base.IFrameworkAccess 'de.audi.atip.hmi.HMIService getHMIService()'
has de.audi.atip.base.IFrameworkAccess 'de.audi.atip.hmi.IHMIServiceApp getHmiServiceApp()'
has de.audi.tghu.fwhmi.FwHMI 'de.audi.atip.hmi.view.Screen[] getCurrentlyActiveCombiScreens()'
has de.audi.tghu.fwhmi.FwHMI 'implements de.audi.atip.hmi.HMIService'
has de.audi.atip.hmi.IHMIServiceApp 'de.audi.atip.hmi.modelaccess.LabelModelApp getLabelModel(int)'
has de.audi.atip.hmi.IHMIServiceApp 'de.audi.atip.hmi.modelaccess.ChoiceModelApp getChoiceModel(int)'
has de.audi.atip.hmi.modelaccess.LabelModelApp 'void setText(java.lang.String)'
has de.audi.atip.hmi.modelaccess.LabelModelApp 'java.lang.String getText()'
has de.audi.atip.hmi.modelaccess.ChoiceModelApp 'int getValue()'
has $V.ScreenWidget 'public int getID()'
has $V.ScreenWidget 'protected int[] replacementIDs;'
has $V.ScreenWidget "protected $V.AbstractWidget[][] replacementWidgets;"
has $V.ScreenWidget 'private int[] viewModelIDs;'
has $V.ScreenWidget 'protected de.audi.atip.hmi.view.HMIView[][] views;'
has $V.AbstractLabelWidget 'protected java.lang.String text;'
has $V.AbstractLabelWidget 'protected int textId;'
has $V.AbstractLabelWidget 'public void setTextId(int)'
has $V.AbstractLabelWidget 'public void setReplacementIDs(int[])'
has $C.CombiLabel "class $C.CombiLabel extends $C.AbstractCombiLabel"
has $C.CombiMultiline "class $C.CombiMultiline extends $C.AbstractCombiLabel"
has $C.CombiChoiceLabel "class $C.CombiChoiceLabel extends $C.AbstractCombiLabel"
has $C.CombiChoiceLabel 'private int[] textIds;'
has $C.CombiChoiceLabel 'public void setContent(int[])'
has $C.CombiScreen "class $C.CombiScreen extends $V.ScreenWidget"
# Own tab texts (FORMAT=artist_title, RADIO=1): written, marked, sent on a repaint.
has $V.AbstractLabelWidget 'public void setText(java.lang.String)'
has $V.AbstractLabelWidget 'protected void updateText()'
has $V.AbstractWidget 'public void setInvalid(boolean)'
has $C.CombiLabel 'public void setInvalid(boolean)'
has $C.CombiLabel 'private int logicalID;'
has $C.AbstractCombiLabel 'protected int signID;'
has de.audi.atip.hmi.combi.ddp2.CombiSignConverter 'public static java.lang.String convertSign(int)'
has $C.CombiScreen 'public void triggerRepaint()'
# RT+ artist and title: the label models the tuner writes (EU).
has de.audi.tghu.tuner.app.amfm.SimpleNpsLabelMgr 'implements de.audi.tghu.tuner.app.amfm.INowPlayingScreenLabels'
has de.audi.tghu.tuner.app.AbstractRTPlusHandler 'class de.audi.tghu.tuner.app.AbstractRTPlusHandler'
M=$(javap -c -p -cp "$LSD" de.audi.tghu.tuner.app.TunerModelBank 2>/dev/null)
for want in 'sipush        10098' 'sipush        10099' 'sipush        10101' 'sipush        10102'; do
    if echo "$M" | grep -F -- "$want" >/dev/null; then echo "ok    TunerModelBank: $want"
    else echo "FAIL  TunerModelBank: $want"; fail=1; fi
done
# The screen this was written for: its id, texts and routing tables.
F=$(javap -c -p -cp "$LSD" de.audi.tghu.combi.hmi.CombiScreenFactory 2>/dev/null |
    sed -n '/public static de.audi.atip.hmi.view.Screen kombiTerminalModePlay(/,/areturn/p')
for want in 'int 190961' 'int 190962' 'int 190963' 'int 190964' 'int 190978' 'int 190979' 'int 190980' \
            'int 190222' 'sipush        1140' 'sipush        1137' 'sipush        1136' 'sipush        1122' \
            'CombiScreen.setReplacementWidgets' 'CombiScreen.setViews'; do
    if echo "$F" | grep -F -- "$want" >/dev/null; then echo "ok    kombiTerminalModePlay: $want"
    else echo "FAIL  kombiTerminalModePlay: $want"; fail=1; fi
done
# The radio screens: id, the station name (10023) routed to CombiLabels with
# logical widget ids.
for r in 'kombiTunSelectFM int 190191 int 190233' 'kombiTunSelectDAB int 190110 int 190004' \
         'kombiTunSelectDABD4 int 190190 int 190654'; do
    set -- $r
    R=$(javap -c -p -cp "$LSD" de.audi.tghu.combi.hmi.CombiScreenFactory 2>/dev/null |
        sed -n "/public static de.audi.atip.hmi.view.Screen $1(/,/areturn/p")
    for want in "$2 $3" "$4 $5" 'sipush        10023' 'CombiLabel."<init>"' 'CombiLabel.setLogicalWidgetID' \
                'CombiScreen.setReplacementWidgets'; do
        if echo "$R" | grep -F -- "$want" >/dev/null; then echo "ok    $1: $want"
        else echo "FAIL  $1: $want"; fail=1; fi
    done
done
[ $fail = 0 ] && echo MEDIATEXT_CHECK_OK || { echo "MEDIATEXT_CHECK_FAILED: do not install on this lsd.jxe"; exit 1; }
