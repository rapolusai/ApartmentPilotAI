package com.rapolus.apartmentpilotai.ui;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.view.*;
import android.widget.*;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.*;
import com.rapolus.apartmentpilotai.R;
import java.math.*;
import java.text.NumberFormat;
import java.util.*;
/** Shared native components following the frozen reference tokens. No WebView. */ public final class Ui {
    public final Context c;
    public Ui(Context c) {
        this.c=c;
    }
    public int dp(float v) {
        return Math.round(v*c.getResources().getDisplayMetrics().density);
    }
    public int color(int r) {
        return ContextCompat.getColor(c,r);
    }
    /** Reference text size, one step larger on tablets. */
    public float sp(float size) {
        return com.rapolus.apartmentpilotai.data.TextScale.size(size,c.getResources().getConfiguration().screenWidthDp);
    }
    public LinearLayout column() {
        LinearLayout l=new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
        return l;
    }
    public LinearLayout row() {
        LinearLayout l=new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
        return l;
    }
    /** "1 flat", "2 flats". */
    public static String count(long n,String one,String many) {
        return n+" "+(n==1?one:many);
    }
    /** User-facing wording for an unconfigured external integration. */
    public static String delivery(String status) {
        return "NOT_CONFIGURED".equals(status)||status==null||status.isEmpty()?"not set up":status.toLowerCase(java.util.Locale.ROOT).replace('_',' ');
    }
    public TextView text(String value,int size,boolean bold,int color) {
        TextView t=new TextView(c);
        // Any raw UTC instant from the server is shown as an IST date and time.
        t.setText(com.rapolus.apartmentpilotai.data.DateText.humanize(value));
        t.setTextSize(sp(size));
        t.setTextColor(color(color));
        if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        t.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
        return t;
    }
    public void gap(LinearLayout l,int size) {
        Space s=new Space(c);
        l.addView(s,new LinearLayout.LayoutParams(1,dp(size)));
    }
    public void heading(LinearLayout l,String title) {
        gap(l,12);
        TextView t=text(title,15,true,R.color.ap_ink);
        // TalkBack lets people jump between headings.
        ViewCompat.setAccessibilityHeading(t,true);
        l.addView(t);
        gap(l,8);
    }
    /** A clickable row reads as one item ("…, double-tap to open") instead of icon, title and detail separately. */
    private void speakAsOne(ViewGroup row,String description) {
        row.setFocusable(true);
        row.setContentDescription(description);
        for(int i=0; i<row.getChildCount(); i++)row.getChildAt(i).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        ViewCompat.replaceAccessibilityAction(row,AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK,"open",null);
    }
    /** Turns a card red so open issues stand out: red tint, red border, red icon and title. */
    public void urgent(LinearLayout body) {
        accent(body,R.color.ap_redbg,R.color.ap_red);
    }
    /** Turns a card green for ordinary updates (join requests, notices, payments), so red keeps meaning "issue". */
    public void calm(LinearLayout body) {
        accent(body,R.color.ap_mint,R.color.ap_green);
    }
    private void accent(LinearLayout body,int background,int ink) {
        if(body.getParent() instanceof MaterialCardView) {
            MaterialCardView card=(MaterialCardView)body.getParent();
            card.setCardBackgroundColor(color(background));
            // Coloured cards stay solid; the frosted fill is only for ordinary glass cards.
            body.setBackground(null);
            card.setStrokeColor(color(ink));
            card.setStrokeWidth(dp(2));
        }
        tint(body,color(ink));
    }
    private void tint(ViewGroup group,int ink) {
        boolean titleDone=false;
        for(int i=0; i<group.getChildCount(); i++) {
            View v=group.getChildAt(i);
            if(v instanceof ImageView)((ImageView)v).setImageTintList(ColorStateList.valueOf(ink));
            else if(v instanceof TextView&&!titleDone){((TextView)v).setTextColor(ink);titleDone=true;}
            else if(v instanceof ViewGroup)tint((ViewGroup)v,ink);
        }
    }
    /** Icon tile colours for the current section: Money green, Issues amber, Community blue, More violet. */
    public static int tileBg=R.color.ap_tile_lime,tileFg=R.color.ap_pine;
    public static void section(String group) {
        switch(group==null?"":group) {
            case "ISSUES"->{tileBg=R.color.ap_tile_amber;tileFg=R.color.ap_amber;}
            case "COMMUNITY"->{tileBg=R.color.ap_tile_blue;tileFg=R.color.ap_blue;}
            case "MORE"->{tileBg=R.color.ap_tile_violet;tileFg=R.color.ap_violet;}
            default->{tileBg=R.color.ap_tile_lime;tileFg=R.color.ap_pine;}
        }
    }
    public LinearLayout card(LinearLayout parent) {
        MaterialCardView card=new MaterialCardView(c);
        card.setRadius(dp(24));
        card.setCardBackgroundColor(0);
        card.setStrokeColor(color(R.color.ap_glass_stroke));
        card.setStrokeWidth(dp(1));
        card.setCardElevation(0);
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);
        cp.bottomMargin=dp(10);
        card.setLayoutParams(cp);
        LinearLayout body=column();
        // Frosted glass: brighter at the top with a thin light edge (bg_glass_card).
        body.setBackgroundResource(R.drawable.bg_glass_card);
        body.setPadding(dp(16),dp(16),dp(16),dp(16));
        card.addView(body);
        parent.addView(card);
        return body;
    }
    /** Small rounded square with a tinted glass fill behind an icon, as on the Home tiles. */
    public ImageView badge(int icon,int fill,int ink,int sizeDp) {
        ImageView image=new ImageView(c);
        image.setImageResource(icon);
        image.setImageTintList(ColorStateList.valueOf(color(ink)));
        int pad=dp(sizeDp/4f);
        image.setPadding(pad,pad,pad,pad);
        android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
        bg.setColor(color(fill));
        bg.setCornerRadius(dp(sizeDp*0.34f));
        image.setBackground(bg);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return image;
    }
    public LinearLayout hero(LinearLayout parent,String label,String amount,String detail) {
        LinearLayout box=column();
        box.setPadding(dp(22),dp(22),dp(22),dp(22));
        // Glass panel with a soft lime light; the key figure is the one highlighted value (lime in dark, pine in light).
        box.setBackgroundResource(R.drawable.bg_glass_hero);
        box.addView(text(label,11,false,R.color.ap_muted));
        gap(box,7);
        TextView b=text(amount,36,true,R.color.ap_pine);
        b.setLetterSpacing(-0.02f);
        box.addView(b);
        gap(box,15);
        box.addView(text(detail,11,false,R.color.ap_sub));
        // Read as "Balance, ₹12,000. detail", not three unrelated lines; the 36sp figure alone has no meaning.
        box.setContentDescription(label+", "+amount+". "+(detail==null?"":detail));
        box.setFocusable(true);
        for(int i=0; i<box.getChildCount(); i++)box.getChildAt(i).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        parent.addView(box);
        gap(parent,14);
        return box;
    }
    public MaterialButton button(LinearLayout l,String title,int icon,boolean primary,Runnable action) {
        MaterialButton b=new MaterialButton(c);
        b.setText(title);
        b.setAllCaps(false);
        b.setTextSize(sp(13));
        b.setCornerRadius(dp(18));
        b.setMinHeight(dp(48));
        b.setInsetTop(0);
        b.setInsetBottom(0);
        b.setBackgroundTintList(ColorStateList.valueOf(color(primary?R.color.ap_pine:R.color.ap_glass)));
        if(!primary) {
            b.setStrokeColor(ColorStateList.valueOf(color(R.color.ap_glass_stroke)));
            b.setStrokeWidth(dp(1));
        }
        b.setTextColor(color(primary?R.color.ap_bg:R.color.ap_ink));
        b.setIconTint(ColorStateList.valueOf(color(primary?R.color.ap_bg:R.color.ap_ink)));
        if(risky(title)) {
            // Delete, Reject, Sign out and similar actions are red so they are never tapped by habit.
            int ink=color(primary?R.color.ap_bg:R.color.ap_red);
            b.setBackgroundTintList(ColorStateList.valueOf(color(primary?R.color.ap_red:R.color.ap_redbg)));
            b.setTextColor(ink);
            b.setIconTint(ColorStateList.valueOf(ink));
        }
        if(icon!=0) {
            b.setIconResource(icon);
            b.setIconSize(dp(19));
            b.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
        }
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);
        p.topMargin=dp(8);
        // A little space below too, so a card placed straight after a button never touches it.
        p.bottomMargin=dp(6);
        b.setLayoutParams(p);
        b.setOnClickListener(v->action.run());
        l.addView(b);
        return b;
    }
    public void iconRow(LinearLayout parent,String title,String detail,int icon,Runnable action) {
        iconRow(parent,title,detail,icon,action,28,13,11,74);
    }
    public void prominentIconRow(LinearLayout parent,String title,String detail,int icon,Runnable action) {
        iconRow(parent,title,detail,icon,action,32,15,13,80);
    }
    private void iconRow(LinearLayout parent,String title,String detail,int icon,Runnable action,int iconSize,int titleSize,int detailSize,int minHeight) {
        LinearLayout r=row();
        r.setMinimumHeight(dp(minHeight));
        r.setPadding(dp(8),dp(9),dp(8),dp(9));
        // Glass phase 2: the icon sits on a soft tinted tile, like the Home shortcuts.
        int tile=iconSize+14;
        ImageView image=badge(icon,tileBg,tileFg,tile);
        r.addView(image,new LinearLayout.LayoutParams(dp(tile),dp(tile)));
        LinearLayout texts=column();
        LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(0,-2,1);
        tp.leftMargin=dp(14);
        texts.setLayoutParams(tp);
        texts.addView(text(title,titleSize,true,R.color.ap_ink));
        if(detail!=null&&!detail.isEmpty()) {
            gap(texts,4);
            texts.addView(text(detail,detailSize,false,R.color.ap_muted));
        }
        r.addView(texts);
        if(action!=null) {
            ImageView chevron=new ImageView(c);
            chevron.setImageResource(R.drawable.ic_arrow_right);
            chevron.setImageTintList(ColorStateList.valueOf(color(R.color.ap_muted)));
            r.addView(chevron,new LinearLayout.LayoutParams(dp(iconSize>28?20:18),dp(iconSize>28?20:18)));
            r.setOnClickListener(v->action.run());
            speakAsOne(r,com.rapolus.apartmentpilotai.data.DateText.humanize(title+(detail==null||detail.isEmpty()?"":". "+detail)));
        } else image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        parent.addView(r);
    }
    public void statusIconRow(LinearLayout parent,String title,String status,String detail,int icon,Runnable action) {
        int foreground,background;
        switch(com.rapolus.apartmentpilotai.data.StatusTone.of(status)) {
            case WAITING: foreground=R.color.ap_amber; background=R.color.ap_ambg; break;
            case REVIEW: foreground=R.color.ap_blue; background=R.color.ap_bluebg; break;
            case UPCOMING: foreground=R.color.ap_violet; background=R.color.ap_vbg; break;
            case DONE: foreground=R.color.ap_green; background=R.color.ap_done_bg; break;
            case PROBLEM: foreground=R.color.ap_red; background=R.color.ap_redbg; break;
            default: foreground=R.color.ap_muted; background=R.color.ap_soft;
        }
        LinearLayout r=row();
        r.setMinimumHeight(dp(74));
        r.setPadding(dp(8),dp(9),dp(8),dp(9));
        ImageView image=badge(icon,background,foreground,44);
        r.addView(image,new LinearLayout.LayoutParams(dp(44),dp(44)));
        LinearLayout texts=column();
        LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(0,-2,1);
        tp.leftMargin=dp(14);
        texts.setLayoutParams(tp);
        texts.addView(text(title,15,true,R.color.ap_ink));
        gap(texts,5);
        LinearLayout meta=row();
        TextView badge=text(status,12,true,foreground);
        badge.setPadding(dp(7),dp(2),dp(7),dp(2));
        android.graphics.drawable.GradientDrawable shape=new android.graphics.drawable.GradientDrawable();
        shape.setColor(color(background));
        shape.setCornerRadius(dp(999));
        badge.setBackground(shape);
        meta.setGravity(Gravity.CENTER_VERTICAL);
        meta.addView(badge,new LinearLayout.LayoutParams(-2,-2));
        boolean longDetail=detail!=null&&detail.length()>24;
        if(detail!=null&&!detail.isEmpty()&&!longDetail) {
            TextView amount=text(" · "+detail,13,false,R.color.ap_muted);
            amount.setGravity(Gravity.CENTER_VERTICAL);
            meta.addView(amount,new LinearLayout.LayoutParams(-2,-2));
        }
        texts.addView(meta);
        if(longDetail) {
            gap(texts,4);
            texts.addView(text(detail,13,false,R.color.ap_muted));
        }
        r.addView(texts);
        if(action!=null) {
            ImageView chevron=new ImageView(c);
            chevron.setImageResource(R.drawable.ic_arrow_right);
            chevron.setImageTintList(ColorStateList.valueOf(color(R.color.ap_muted)));
            r.addView(chevron,new LinearLayout.LayoutParams(dp(20),dp(20)));
            r.setOnClickListener(v->action.run());
            speakAsOne(r,com.rapolus.apartmentpilotai.data.DateText.humanize(title+". "+status+(detail==null||detail.isEmpty()?"":", "+detail)));
        } else image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        parent.addView(r);
    }
    public void kv(LinearLayout l,String key,String value) {
        LinearLayout r=row();
        r.setPadding(0,dp(9),0,dp(9));
        TextView a=text(key,12,false,R.color.ap_muted);
        a.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        TextView b=text(value,12,true,R.color.ap_ink);
        b.setGravity(Gravity.END);
        b.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        r.addView(a);
        r.addView(b);
        l.addView(r);
    }
    public void empty(LinearLayout l,String title,String detail) {
        empty(l,R.drawable.ic_building,title,detail);
    }
    /** Empty list with an icon that matches the screen. */
    public void empty(LinearLayout l,int icon,String title,String detail) {
        LinearLayout b=card(l);
        b.setGravity(Gravity.CENTER);
        ImageView i=badge(icon,tileBg,tileFg,60);
        b.addView(i,new LinearLayout.LayoutParams(dp(60),dp(60)));
        gap(b,8);
        TextView h=text(title,16,true,R.color.ap_ink);
        h.setGravity(Gravity.CENTER);
        b.addView(h);
        gap(b,4);
        TextView p=text(detail,12,false,R.color.ap_muted);
        p.setGravity(Gravity.CENTER);
        b.addView(p);
    }
    public void state(LinearLayout parent,int icon,String title,String detail,int accentColor,int backgroundColor) {
        LinearLayout box=column();
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(18),dp(24),dp(18),dp(18));
        ImageView image=new ImageView(c);
        image.setImageResource(icon);
        image.setImageTintList(ColorStateList.valueOf(color(accentColor)));
        image.setPadding(dp(24),dp(24),dp(24),dp(24));
        android.graphics.drawable.GradientDrawable background=new android.graphics.drawable.GradientDrawable();
        background.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        background.setCornerRadius(dp(29));
        background.setColor(color(backgroundColor));
        image.setBackground(background);
        image.setContentDescription(title);
        box.addView(image,new LinearLayout.LayoutParams(dp(87),dp(87)));
        gap(box,21);
        TextView heading=text(title,25,true,R.color.ap_ink);
        heading.setGravity(Gravity.CENTER);
        box.addView(heading);
        gap(box,9);
        TextView message=text(detail,12,false,R.color.ap_muted);
        message.setGravity(Gravity.CENTER);
        message.setMaxWidth(dp(280));
        box.addView(message);
        parent.addView(box);
        gap(parent,8);
    }
    /**
     * Short confirmation shown above the bottom navigation. Longer messages stay until OK or about 8 seconds,
     * so they can be read in full.
     */
    public void message(String text,boolean longer) {
        View root=c instanceof android.app.Activity?((android.app.Activity)c).findViewById(R.id.root):null;
        if(root==null) {
            Toast.makeText(c,text,longer?Toast.LENGTH_LONG:Toast.LENGTH_SHORT).show();
            return;
        }
        com.google.android.material.snackbar.Snackbar bar=com.google.android.material.snackbar.Snackbar.make(root,text,longer?8000:com.google.android.material.snackbar.Snackbar.LENGTH_SHORT);
        View nav=root.findViewById(R.id.navigation);
        if(nav!=null&&nav.getVisibility()==View.VISIBLE)bar.setAnchorView(nav);
        TextView label=bar.getView().findViewById(com.google.android.material.R.id.snackbar_text);
        if(label!=null)label.setMaxLines(4);
        if(longer)bar.setAction("OK",v-> {});
        // Strong pine bar with light text so messages are easy to notice and read.
        bar.setBackgroundTint(color(R.color.ap_pine));
        bar.setTextColor(color(R.color.ap_bg));
        bar.setActionTextColor(color(R.color.ap_lime));
        bar.show();
    }
    public void note(LinearLayout l,String message) {
        TextView t=text(message,11,false,R.color.ap_sub);
        t.setPadding(dp(12),dp(12),dp(12),dp(12));
        l.addView(t);
    }
    public void confirm(String title,String message,String positive,Runnable action) {
        LinearLayout body=column();
        body.setPadding(dp(24),dp(6),dp(24),dp(10));
        body.addView(text(message,13,false,R.color.ap_sub));
        gap(body,15);
        LayoutInflater.from(c).inflate(R.layout.view_brand_footer,body,true);
        androidx.appcompat.app.AlertDialog dialog=new MaterialAlertDialogBuilder(c).setTitle(title).setView(body).setNegativeButton("Cancel",null).setPositiveButton(positive,(d,w)->action.run()).show();
        if(risky(positive)) {
            Button ok=dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE);
            if(ok!=null) {
                ok.setBackgroundTintList(ColorStateList.valueOf(color(R.color.ap_red)));
                ok.setTextColor(color(R.color.ap_bg));
            }
        }
    }
    private static final Set<String> RISKY_FIRST_WORDS=new HashSet<>(Arrays.asList("delete","reject","remove","revoke","disable","reverse","end","deactivate"));
    /** True for labels that destroy, refuse or end something, e.g. "Delete my account", "Reject payment", "Sign out". */
    public static boolean risky(String label) {
        if(label==null)return false;
        String l=label.trim().toLowerCase(Locale.ROOT);
        if(l.startsWith("sign out")||l.startsWith("cancel booking"))return true;
        String first=l.split("[^a-z]+",2)[0];
        return RISKY_FIRST_WORDS.contains(first);
    }
    public static String money(Object n) {
        try {
            NumberFormat f=NumberFormat.getCurrencyInstance(new Locale("en","IN"));
            return f.format(new BigDecimal(String.valueOf(n)));
        } catch(Exception e) {
            return "₹0.00";
        }
    }
    public static BigDecimal decimal(Object n) {
        try {
            return new BigDecimal(String.valueOf(n));
        } catch(Exception e) {
            return BigDecimal.ZERO;
        }
    }
    public static final class Fields {
        private final Ui ui;
        private final LinearLayout parent;
        private final Map<String,EditText> inputs=new LinkedHashMap<>();
        private final Map<String,String[]> selectValues=new LinkedHashMap<>();
        private final Map<String,String[]> selectLabels=new LinkedHashMap<>();
        private final Map<String,CheckBox> checks=new LinkedHashMap<>();
        // Date fields show "25 Oct 2026, 5:00 PM"; this holds the value sent to the server.
        private final Map<String,String> dateValues=new LinkedHashMap<>();
        private final Map<String,Boolean> dateTimes=new LinkedHashMap<>();
        private final Map<String,Integer> selectIndex=new LinkedHashMap<>();
        private final Map<String,AutoCompleteTextView> selectBoxes=new LinkedHashMap<>();
        public Fields(Ui ui,LinearLayout parent) {
            this.ui=ui;
            this.parent=parent;
        }
        public void placeholder(String key,String value) {
            EditText edit=inputs.get(key);
            if(edit==null)return;
            android.view.ViewParent ancestor=edit.getParent();
            while(ancestor instanceof View&&!(ancestor instanceof TextInputLayout))ancestor=ancestor.getParent();
            if(ancestor instanceof TextInputLayout)((TextInputLayout)ancestor).setPlaceholderText(value);
        }
        public EditText field(String key,String typedLabel,String value,int inputType) {
            boolean inviteExpiry=key.equals("expiry");
            boolean dateField=typedLabel.contains("YYYY-MM-DD")||java.util.Arrays.asList("startOn","endOn","nextOn","paidOn","receivedOn","dueDate","completedOn","amcEnd","expiry").contains(key);
            boolean pickTime=com.rapolus.apartmentpilotai.data.DateField.hasTime(typedLabel);
            String label=dateField?com.rapolus.apartmentpilotai.data.DateField.label(typedLabel):typedLabel;
            TextInputLayout wrap=new TextInputLayout(ui.c);
            wrap.setHint(inviteExpiry?null:label);
            wrap.setBoxBackgroundMode(TextInputLayout.BOX_BACKGROUND_OUTLINE);
            int fieldRadius=ui.dp(inviteExpiry?11:13);
            wrap.setBoxCornerRadii(fieldRadius,fieldRadius,fieldRadius,fieldRadius);
            wrap.setBoxBackgroundColor(ui.color(R.color.ap_glass));
            TextInputEditText edit=new TextInputEditText(wrap.getContext());
            edit.setContentDescription(label);
            edit.setInputType(inputType);
            edit.setText(value);
            edit.setSingleLine((inputType&android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE)==0);
            // setSingleLine can replace the transformation; password masking must be last.
            if((key.equalsIgnoreCase("pin")||key.toLowerCase(java.util.Locale.ROOT).endsWith("pin"))) {
                wrap.setEndIconMode(TextInputLayout.END_ICON_PASSWORD_TOGGLE);
                edit.setTransformationMethod(android.text.method.PasswordTransformationMethod.getInstance());
            }
            edit.setTextSize(ui.sp(13f));
            edit.setTextColor(ui.color(R.color.ap_ink));
            edit.setMinHeight(ui.dp(inviteExpiry?42:50));
            wrap.addView(edit,new LinearLayout.LayoutParams(-1,-2));
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);
            p.bottomMargin=ui.dp(16);
            if(inviteExpiry) {
                parent.addView(ui.text(label,11,true,R.color.ap_sub));
                ui.gap(parent,5);
            }
            parent.addView(wrap,p);
            inputs.put(key,edit);
            if(dateField&&!inviteExpiry) {
                // Picked, not typed: tapping the field opens the calendar (and clock for times).
                dateValues.put(key,value==null?"":value.trim());
                dateTimes.put(key,pickTime);
                edit.setText(com.rapolus.apartmentpilotai.data.DateField.display(value,pickTime));
                edit.setFocusable(false);
                edit.setCursorVisible(false);
                edit.setLongClickable(false);
                edit.setOnClickListener(v->pickDate(key,edit,label));
            }
            if(dateField) {
                wrap.setEndIconMode(TextInputLayout.END_ICON_CUSTOM);
                wrap.setEndIconDrawable(R.drawable.ic_calendar);
                wrap.setEndIconContentDescription("Choose date");
                if(inviteExpiry)wrap.setEndIconOnClickListener(v-> {
                    java.time.LocalDate current=java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"));
                    try {
                        current=java.time.LocalDate.parse(edit.getText().toString(),java.time.format.DateTimeFormatter.ofPattern("dd-MM-uuuu",java.util.Locale.ROOT));
                    } catch(Exception ignored) {
                    }
                    new android.app.DatePickerDialog(ui.c,(picker,year,month,day)->edit.setText(java.time.LocalDate.of(year,month+1,day).format(java.time.format.DateTimeFormatter.ofPattern("dd-MM-uuuu",java.util.Locale.ROOT))),current.getYear(),current.getMonthValue()-1,current.getDayOfMonth()).show();
                });
                else wrap.setEndIconOnClickListener(v->pickDate(key,edit,label));
            }
            return edit;
        }
        private void pickDate(String key,EditText edit,String label) {
            boolean time=Boolean.TRUE.equals(dateTimes.get(key));
            String previous=dateValues.containsKey(key)?dateValues.get(key):"";
            java.time.LocalDateTime current=java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")).atTime(17,0);
            try {
                current=previous.length()>=16?java.time.LocalDateTime.parse(previous.substring(0,16)):java.time.LocalDate.parse(previous.substring(0,10)).atTime(17,0);
            } catch(Exception ignored) {
            }
            final java.time.LocalDateTime start=current;
            android.app.DatePickerDialog dialog=new android.app.DatePickerDialog(ui.c,(picker,year,month,day)-> {
                if(time) {
                    new android.app.TimePickerDialog(ui.c,(clock,hour,minute)->setDate(key,edit,com.rapolus.apartmentpilotai.data.DateField.value(year,month+1,day,hour,minute,true)),start.getHour(),start.getMinute(),false).show();
                } else setDate(key,edit,com.rapolus.apartmentpilotai.data.DateField.value(year,month+1,day,0,0,false));
            },start.getYear(),start.getMonthValue()-1,start.getDayOfMonth());
            if(label.toLowerCase(java.util.Locale.ROOT).contains("optional"))dialog.setButton(android.content.DialogInterface.BUTTON_NEUTRAL,"Clear",(d,w)->setDate(key,edit,""));
            dialog.show();
        }
        private void setDate(String key,EditText edit,String value) {
            dateValues.put(key,value);
            edit.setText(com.rapolus.apartmentpilotai.data.DateField.display(value,Boolean.TRUE.equals(dateTimes.get(key))));
        }
        public void limit(String key,int max) {
            EditText edit=inputs.get(key);
            if(edit!=null)edit.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(max)});
        }
        public void select(String key,String label,String[] labels,String[] values) {
            // Same rounded outlined box as text fields, with a dropdown list.
            TextInputLayout wrap=new TextInputLayout(ui.c,null,com.google.android.material.R.attr.textInputOutlinedExposedDropdownMenuStyle);
            wrap.setHint(label);
            int fieldRadius=ui.dp(13);
            wrap.setBoxCornerRadii(fieldRadius,fieldRadius,fieldRadius,fieldRadius);
            wrap.setBoxBackgroundColor(ui.color(R.color.ap_glass));
            com.google.android.material.textfield.MaterialAutoCompleteTextView box=new com.google.android.material.textfield.MaterialAutoCompleteTextView(wrap.getContext());
            box.setInputType(android.text.InputType.TYPE_NULL);
            box.setTextSize(ui.sp(13));
            box.setTextColor(ui.color(R.color.ap_ink));
            box.setMinHeight(ui.dp(50));
            box.setContentDescription(label);
            box.setDropDownBackgroundResource(R.drawable.bg_glass_menu);
            box.setAdapter(new ArrayAdapter<String>(ui.c,android.R.layout.simple_list_item_1,labels) {
                // Always list every option, whatever is currently selected.
                @Override public Filter getFilter() {
                    return new Filter() {
                        @Override protected FilterResults performFiltering(CharSequence constraint) {
                            FilterResults r=new FilterResults();
                            r.values=labels;
                            r.count=labels.length;
                            return r;
                        }
                        @Override protected void publishResults(CharSequence constraint,FilterResults results) {
                            notifyDataSetChanged();
                        }
                    };
                }
            });
            wrap.addView(box,new LinearLayout.LayoutParams(-1,-2));
            wrap.setEndIconMode(TextInputLayout.END_ICON_DROPDOWN_MENU);
            box.setText(labels.length==0?"":labels[0],false);
            selectIndex.put(key,0);
            box.setOnItemClickListener((list,view,position,id)->selectIndex.put(key,position));
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);
            p.bottomMargin=ui.dp(16);
            parent.addView(wrap,p);
            selectBoxes.put(key,box);
            selectValues.put(key,values);
            selectLabels.put(key,labels);
        }
        public void check(String key,String label,boolean checked) {
            CheckBox b=new CheckBox(ui.c);
            b.setText(label);
            b.setTextSize(ui.sp(12));
            b.setChecked(checked);
            b.setTextColor(ui.color(R.color.ap_sub));
            parent.addView(b);
            ui.gap(parent,8);
            checks.put(key,b);
        }
        public String get(String key) {
            if(dateValues.containsKey(key))return dateValues.get(key);
            if(inputs.containsKey(key))return inputs.get(key).getText().toString().trim();
            if(selectBoxes.containsKey(key)) {
                String[] values=selectValues.get(key);
                return values.length==0?"":values[selectIndex.get(key)];
            }
            return "";
        }
        public boolean checked(String key) {
            return checks.containsKey(key)&&checks.get(key).isChecked();
        }
        public org.json.JSONObject values() {
            org.json.JSONObject j=new org.json.JSONObject();
            try {
                for(String key:inputs.keySet())j.put(key,get(key));
                for(String key:selectBoxes.keySet())j.put(key,get(key));
                for(String key:checks.keySet())j.put(key,checked(key));
            } catch(org.json.JSONException e) {
                throw new IllegalStateException(e);
            }
            return j;
        }
        public void restore(org.json.JSONObject j) {
            if(j==null)return;
            for(String k:inputs.keySet())if(j.has(k)) {
                if(dateValues.containsKey(k))setDate(k,inputs.get(k),j.optString(k));
                else inputs.get(k).setText(j.optString(k));
            }
            for(String k:checks.keySet())if(j.has(k))checks.get(k).setChecked(j.optBoolean(k));
            for(String k:selectBoxes.keySet())for(int i=0; i<selectValues.get(k).length; i++)if(selectValues.get(k)[i].equals(j.optString(k))) {
                selectIndex.put(k,i);
                selectBoxes.get(k).setText(selectLabels.get(k)[i],false);
            }
        }
    }
}
