package com.rapolus.apartmentpilotai.ui;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import com.rapolus.apartmentpilotai.R;
import org.json.*;
import java.time.*;
import java.util.*;
/**
 * Guided setup wizard. The server owns progress (GET /setup) and re-checks every step, so this screen only
 * shows one step at a time, saves through the existing endpoints, then asks the server to mark the step done.
 */
public final class SetupScreens {
    private static final int TEXT=InputType.TYPE_CLASS_TEXT,NUM=InputType.TYPE_CLASS_NUMBER,MONEY=InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL;
    public static final String PLAY_LINK="https://play.google.com/store/apps/details?id=com.rapolus.apartmentpilotai";
    private final FeatureHost h;
    private final Ui u;
    private LinearLayout b;
    /** The server's step list and current step key, kept so combined screens know which steps are still open. */
    private JSONArray steps=new JSONArray();
    private String current="";
    /** Admin screens: several server steps are finished from one screen, in the server's order. */
    static final List<String> FLAT_KEYS=Arrays.asList("blocks","flats");
    static final List<String> MONEY_KEYS=Arrays.asList("payment","maintenance","late_fee","opening_balance","old_dues");
    public SetupScreens(FeatureHost host) {
        h=host;
        u=h.components();
    }
    public boolean render(String route) {
        b=h.body();
        switch(route) {
            case "setup":
                wizard();
                return true;
            case "setup-members":
                members();
                return true;
            default:
                return false;
        }
    }
    // ---------- shared helpers ----------
    private static JSONObject obj(Object...args) {
        JSONObject j=new JSONObject();
        try {
            for(int i=0; i<args.length; i+=2)j.put(args[i].toString(),args[i+1]);
        } catch(JSONException e) {
            throw new IllegalArgumentException(e);
        }
        return j;
    }
    private void get(String path,FeatureHost.Reply reply) {
        h.requestApi("GET",path,null,reply);
    }
    private void post(String path,JSONObject body,FeatureHost.Reply reply) {
        h.requestApi("POST",path,body,reply);
    }
    private JSONObject command(JSONObject body) {
        try {
            body.put("requestKey",h.commandKey());
        } catch(JSONException e) {
            throw new IllegalArgumentException(e);
        }
        return body;
    }
    /** Tells the server the step is done; the server re-checks the real data before accepting it. */
    private void complete(String key) {
        post("/setup/steps/"+key+"/complete",new JSONObject(),r-> {
            h.resetCommandKey();
            h.refreshPage();
        });
    }
    private void safe(Runnable fn) {
        try {
            fn.run();
        } catch(Exception e) {
            h.problem(e.getMessage()==null?"Check the entered values.":e.getMessage());
        }
    }
    private com.google.android.material.button.MaterialButton primary(LinearLayout parent,String label,Runnable action) {
        return u.button(parent,label,R.drawable.ic_arrow_right,true,()->safe(action));
    }
    private com.google.android.material.button.MaterialButton secondary(LinearLayout parent,String label,int icon,Runnable action) {
        return u.button(parent,label,icon,false,()->safe(action));
    }
    private GradientDrawable round(int color,float radiusDp) {
        GradientDrawable d=new GradientDrawable();
        d.setColor(u.color(color));
        d.setCornerRadius(u.dp(radiusDp));
        return d;
    }
    /** A row of tap-to-pick chips; returns a holder whose value changes on tap. */
    private String[] chips(LinearLayout parent,String label,String[] labels,String[] values,String selected,Runnable changed) {
        String[] holder= {
            selected
        };
        if(label!=null&&!label.isEmpty())parent.addView(u.text(label,12,true,R.color.ap_sub));
        u.gap(parent,6);
        HorizontalScrollView scroll=new HorizontalScrollView(u.c);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row=u.row();
        row.setLayoutParams(new FrameLayout.LayoutParams(-2,-2));
        List<TextView> all=new ArrayList<>();
        for(int i=0; i<labels.length; i++) {
            TextView chip=u.text(labels[i],14,true,R.color.ap_ink);
            chip.setPadding(u.dp(16),u.dp(10),u.dp(16),u.dp(10));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);
            lp.rightMargin=u.dp(8);
            chip.setLayoutParams(lp);
            chip.setMinHeight(u.dp(44));
            chip.setGravity(Gravity.CENTER);
            final String value=values[i];
            chip.setContentDescription(labels[i]);
            chip.setOnClickListener(v-> {
                holder[0]=value;
                for(int k=0; k<all.size(); k++)styleChip(all.get(k),values[k].equals(holder[0]));
                if(changed!=null)changed.run();
            });
            styleChip(chip,value.equals(selected));
            all.add(chip);
            row.addView(chip);
        }
        scroll.addView(row);
        parent.addView(scroll);
        u.gap(parent,14);
        return holder;
    }
    private void styleChip(TextView chip,boolean on) {
        GradientDrawable d=round(on?R.color.ap_pine:R.color.ap_soft,22);
        if(!on)d.setStroke(u.dp(1),u.color(R.color.ap_line));
        chip.setBackground(d);
        chip.setTextColor(u.color(on?R.color.ap_bg:R.color.ap_ink));
        chip.setSelected(on);
    }
    /** A big +/- number picker (no typing). */
    private int[] stepper(LinearLayout parent,String label,int value,int min,int max,Runnable changed) {
        int[] holder= {
            value
        };
        LinearLayout row=u.row();
        TextView title=u.text(label,14,true,R.color.ap_ink);
        row.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        TextView minus=u.text("−",22,true,R.color.ap_ink),plus=u.text("+",22,true,R.color.ap_ink),shown=u.text(String.valueOf(value),18,true,R.color.ap_ink);
        for(TextView t:new TextView[] {
            minus,plus
        }) {
            t.setGravity(Gravity.CENTER);
            t.setBackground(round(R.color.ap_soft,22));
        }
        minus.setContentDescription("Less "+label);
        plus.setContentDescription("More "+label);
        shown.setGravity(Gravity.CENTER);
        row.addView(minus,new LinearLayout.LayoutParams(u.dp(48),u.dp(48)));
        row.addView(shown,new LinearLayout.LayoutParams(u.dp(56),-2));
        row.addView(plus,new LinearLayout.LayoutParams(u.dp(48),u.dp(48)));
        minus.setOnClickListener(v-> {
            if(holder[0]>min) {
                holder[0]--;
                shown.setText(String.valueOf(holder[0]));
                if(changed!=null)changed.run();
            }
        });
        plus.setOnClickListener(v-> {
            if(holder[0]<max) {
                holder[0]++;
                shown.setText(String.valueOf(holder[0]));
                if(changed!=null)changed.run();
            }
        });
        parent.addView(row);
        u.gap(parent,12);
        return holder;
    }
    private static String text(JSONObject j,String key) {
        return j==null||j.isNull(key)?"":j.optString(key);
    }
    // ---------- the wizard frame ----------
    private void wizard() {
        moneyRows=null;
        h.pageTitle("Setup");
        get("/setup",r-> {
            JSONObject s=(JSONObject)r;
            if(s.optBoolean("requiredComplete")) {
                finished(s);
                return;
            }
            steps=s.getJSONArray("steps");
            current=s.optString("current");
            int index=0;
            JSONObject step=null;
            for(int i=0; i<steps.length(); i++)if(steps.getJSONObject(i).optString("key").equals(current)) {
                index=i;
                step=steps.getJSONObject(i);
            }
            if(step==null)return;
            if("ADMIN".equals(s.optString("role"))) {
                adminFrame();
                return;
            }
            header(steps,index,s.optInt("done"),s.optInt("total"),s.optInt("percent"));
            b.addView(u.text(step.optString("title"),22,true,R.color.ap_ink));
            u.gap(b,8);
            LinearLayout why=u.column();
            why.setPadding(u.dp(14),u.dp(12),u.dp(14),u.dp(12));
            why.setBackground(round(R.color.ap_mint,14));
            why.addView(u.text("Why this matters",11,true,R.color.ap_green));
            u.gap(why,3);
            why.addView(u.text(step.optString("why"),13,false,R.color.ap_ink));
            b.addView(why);
            u.gap(b,16);
            step(current);
            u.gap(b,22);
            TextView out=u.text("Sign out and continue later",12,false,R.color.ap_muted);
            out.setGravity(Gravity.CENTER);
            out.setMinHeight(u.dp(44));
            out.setOnClickListener(v->h.exitSession());
            b.addView(out);
        });
    }
    // ---------- Admin: two short screens, then "You're ready" ----------
    private boolean isDone(String key) {
        for(int i=0; i<steps.length(); i++) {
            JSONObject st=steps.optJSONObject(i);
            if(st!=null&&key.equals(st.optString("key")))return st.optBoolean("done");
        }
        return true;
    }
    private String group(String key) {
        if(FLAT_KEYS.contains(key))return "flats";
        if(MONEY_KEYS.contains(key))return "money";
        return key;
    }
    /** Admin wizard: Apartment details only if sign-up did not already finish it, then Flats, then Money. */
    private void adminFrame() {
        if("invite".equals(current)) {
            ready();
            return;
        }
        List<String> groups=new ArrayList<>();
        if(!isDone("apartment"))groups.add("apartment");
        groups.add("flats");
        groups.add("money");
        String now=group(current);
        int index=Math.max(0,groups.indexOf(now)),total=groups.size();
        String title="flats".equals(now)?"Your flats":"money".equals(now)?"Monthly maintenance":"Apartment details";
        h.pageTitle("Setup");
        String line="Step "+(index+1)+" of "+total+("flats".equals(now)||"apartment".equals(now)?" · about 2 minutes":"");
        b.addView(u.text(line,12,true,R.color.ap_sub));
        u.gap(b,8);
        ProgressBar bar=new ProgressBar(u.c,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgress((index+1)*100/total);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(u.color(R.color.ap_pine)));
        bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(u.color(R.color.ap_line)));
        bar.setContentDescription(line);
        b.addView(bar,new LinearLayout.LayoutParams(-1,u.dp(8)));
        u.gap(b,16);
        b.addView(u.text(title,22,true,R.color.ap_ink));
        u.gap(b,4);
        String why="flats".equals(now)?"Families pick their own flat from this list when they join, so match your real door numbers.":"money".equals(now)?"A bill for every flat is made from this amount each month. Everything else here is optional.":"Residents see this name and address on every screen.";
        b.addView(u.text(why,13,false,R.color.ap_sub));
        u.gap(b,14);
        if("flats".equals(now))flatsScreen();
        else if("money".equals(now))moneyScreen();
        else apartment();
        u.gap(b,22);
        TextView out=u.text("Sign out and continue later",12,false,R.color.ap_muted);
        out.setGravity(Gravity.CENTER);
        out.setMinHeight(u.dp(44));
        out.setOnClickListener(v->h.exitSession());
        b.addView(out);
    }
    /** Marks the given steps done one after another (the server re-checks each), then runs next. */
    private void completeAll(List<String> keys,int i,Runnable next) {
        while(i<keys.size()&&isDone(keys.get(i)))i++;
        if(i>=keys.size()) {
            h.resetCommandKey();
            next.run();
            return;
        }
        final int at=i;
        post("/setup/steps/"+keys.get(at)+"/complete",new JSONObject(),r-> {
            markDone(keys.get(at));
            completeAll(keys,at+1,next);
        });
    }
    private void markDone(String key) {
        for(int i=0; i<steps.length(); i++) {
            JSONObject st=steps.optJSONObject(i);
            if(st!=null&&key.equals(st.optString("key")))try {
                st.put("done",true);
            } catch(JSONException ignored) {
            }
        }
    }
    /** Screen 1: blocks and the flat builder together. */
    private void flatsScreen() {
        get("/ops/blocks",br-> {
            JSONArray blocks=(JSONArray)br;
            get("/ops/flats",fr-> {
                JSONArray flats=(JSONArray)fr;
                blockPicker(blocks);
                new FlatGenerator(h,u,b,blocks,flats,this::saveBlocksAndFlats,()->completeAll(FLAT_KEYS,0,this::afterFlats)).show();
            });
        });
    }
    /** Once the flats exist, the Admin says which flat they live in (or none), then moves on to maintenance. */
    private void afterFlats() {
        boolean linked=!h.client().account().isNull("flatId")&&!h.client().account().optString("flatId").isEmpty();
        if(linked||h.pageDraft("setup-myflat").optBoolean("answered")) {
            h.refreshPage();
            return;
        }
        b.removeAllViews();
        h.pageTitle("Setup");
        b.addView(u.text("Your flat",22,true,R.color.ap_ink));
        u.gap(b,4);
        b.addView(u.text("One login does both: you manage the apartment and pay for your own flat.",13,false,R.color.ap_sub));
        u.gap(b,14);
        MyFlat.picker(h,b,"Next",()-> {
            h.savePageDraft("setup-myflat",obj("answered",true));
            h.refreshPage();
        });
    }
    private List<String> draftBlockNames(JSONArray existing) {
        List<String> names=new ArrayList<>();
        JSONArray chosen=h.pageDraft("setup-blocks").optJSONArray("names");
        if(chosen!=null)for(int i=0; i<chosen.length(); i++)names.add(chosen.optString(i));
        if(names.isEmpty())for(int i=0; i<existing.length(); i++)names.add(existing.optJSONObject(i).optString("name"));
        if(names.isEmpty())names.add("A");
        return names;
    }
    private void saveBlockNames(List<String> names,boolean rename) {
        JSONArray arr=new JSONArray();
        for(String n:names)arr.put(n);
        h.savePageDraft("setup-blocks",obj("count",names.size(),"names",arr,"rename",rename));
        // Flat numbers depend on the block names, so a built preview is rebuilt.
        h.clearPageDraft("setup-flats");
        h.refreshPage();
    }
    /** How many blocks (tap 1–6), named A, B, C… with an optional rename. */
    private void blockPicker(JSONArray existing) {
        List<String> names=draftBlockNames(existing);
        boolean renaming=h.pageDraft("setup-blocks").optBoolean("rename");
        LinearLayout c=u.card(b);
        String[][] count=new String[1][];
        count[0]=chips(c,"Blocks or towers",new String[] {
            "1","2","3","4","5","6"
        }
        ,new String[] {
            "1","2","3","4","5","6"
        }
        ,String.valueOf(Math.min(6,names.size())),()-> {
            int n=Integer.parseInt(count[0][0]);
            List<String> next=new ArrayList<>();
            for(int k=0; k<n; k++)next.add(k<names.size()?names.get(k):String.valueOf((char)('A'+k)));
            saveBlockNames(next,false);
        });
        if(!renaming) {
            TextView line=u.text("Names: "+String.join(", ",names)+"   ·   Rename",13,false,R.color.ap_pine);
            line.setMinHeight(u.dp(44));
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setContentDescription("Block names "+String.join(", ",names)+". Tap to rename.");
            line.setOnClickListener(v->saveBlockNames(names,true));
            c.addView(line);
            return;
        }
        Ui.Fields f=new Ui.Fields(u,c);
        List<EditText> inputs=new ArrayList<>();
        for(int i=0; i<names.size(); i++) {
            EditText e=f.field("block"+i,names.size()==1?"Building name (optional)":"Block "+(i+1),names.get(i),TEXT);
            e.setFilters(new android.text.InputFilter[] {
                new android.text.InputFilter.LengthFilter(20)
            });
            inputs.add(e);
        }
        u.button(c,"Done",R.drawable.ic_check,false,()->safe(()-> {
            List<String> chosen=new ArrayList<>();
            Set<String> seen=new HashSet<>();
            for(EditText e:inputs) {
                String name=e.getText().toString().trim().toUpperCase(Locale.ROOT);
                if(name.isEmpty())name=String.valueOf((char)('A'+chosen.size()));
                if(!name.matches("[A-Z0-9][A-Z0-9 -]{0,19}"))throw new IllegalArgumentException("Block names use letters and numbers only.");
                if(!seen.add(name))throw new IllegalArgumentException("Each block needs a different name.");
                chosen.add(name);
            }
            saveBlockNames(chosen,false);
        }));
    }
    /** Creates any new blocks, saves every flat in one call, then finishes Blocks and Flats. */
    private void saveBlocksAndFlats(JSONArray flats) {
        get("/ops/blocks",br-> {
            JSONArray existing=(JSONArray)br;
            Set<String> have=new HashSet<>();
            for(int i=0; i<existing.length(); i++)have.add(existing.optJSONObject(i).optString("name"));
            Set<String> wanted=new LinkedHashSet<>();
            for(int i=0; i<flats.length(); i++)wanted.add(flats.optJSONObject(i).optString("block"));
            JSONArray names=new JSONArray();
            for(String n:wanted)names.put(n);
            createBlocksThen(names,0,have,()->post("/ops/flats/bulk",command(obj("flats",flats)),x-> {
                h.resetCommandKey();
                h.clearPageDraft("setup-flats");
                h.clearPageDraft("setup-blocks");
                completeAll(FLAT_KEYS,0,this::afterFlats);
            }));
        });
    }
    private void createBlocksThen(JSONArray names,int i,Set<String> have,Runnable next) {
        if(i>=names.length()) {
            next.run();
            return;
        }
        String name=names.optString(i);
        if(name.isEmpty()||have.contains(name)) {
            createBlocksThen(names,i+1,have,next);
            return;
        }
        post("/ops/blocks",command(obj("name",name)),x-> {
            h.resetCommandKey();
            have.add(name);
            createBlocksThen(names,i+1,have,next);
        });
    }
    /** Screen 2: the amount, with payment, late fee and starting money as optional one-tap rows. */
    private void moneyScreen() {
        String panel=h.pageDraft("setup-money").optString("panel");
        if(!panel.isEmpty()) {
            TextView back=u.text("‹  Back to maintenance",14,true,R.color.ap_pine);
            back.setMinHeight(u.dp(44));
            back.setGravity(Gravity.CENTER_VERTICAL);
            back.setOnClickListener(v->closePanel());
            b.addView(back);
            u.gap(b,6);
            if("payment".equals(panel))payment(false);
            else if("late".equals(panel))lateFee("late_fee",false);
            else openingBalance();
            return;
        }
        get("/ops/settings",sr-> {
            JSONObject settings=(JSONObject)sr;
            moneyRows=()->moneyOptions(settings);
            maintenance();
        });
    }
    /** Drawn by the maintenance part just above its Save button. */
    private Runnable moneyRows;
    private void moneyOptions(JSONObject s) {
        LinearLayout c=u.card(b);
        boolean upi=!text(s,"upi").isEmpty(),bank=!text(s,"account").isEmpty();
        optionRow(c,"How residents pay",upi?"UPI · "+text(s,"upi"):bank?"Bank · "+text(s,"bank")+" "+text(s,"account"):"Cash for now",upi||bank?"Change":"Add UPI / bank","payment");
        String late=s.optBoolean("lateEnabled")?Ui.money(s.opt("lateFee"))+" after "+s.optInt("graceDays")+" days":"No late fee";
        String rem=!s.has("reminders")||s.optBoolean("reminders")?"reminders on":"reminders off";
        optionRow(c,"Late fee & reminders",late+" · "+rem,"Change","late");
        boolean opened=!text(s,"openingDate").isEmpty();
        optionRow(c,"Starting money",opened?Ui.money(s.opt("openingAmount"))+" from "+text(s,"openingDate"):"Start fresh · ₹0",opened?"":"Change","opening");
        CheckBox owe=new CheckBox(u.c);
        owe.setText("Some flats owe money from before (add it after setup)");
        owe.setTextSize(u.sp(13));
        owe.setTextColor(u.color(R.color.ap_ink));
        owe.setMinHeight(u.dp(48));
        owe.setChecked(h.pageDraft("setup-money").optBoolean("oldDues"));
        owe.setOnCheckedChangeListener((v,on)->h.savePageDraft("setup-money",obj("oldDues",on)));
        c.addView(owe);
        u.gap(b,8);
    }
    private void optionRow(LinearLayout parent,String title,String value,String action,String panel) {
        LinearLayout row=u.row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(u.dp(52));
        LinearLayout words=u.column();
        words.addView(u.text(title,14,true,R.color.ap_ink));
        words.addView(u.text(value,12,false,R.color.ap_sub));
        row.addView(words,new LinearLayout.LayoutParams(0,-2,1));
        if(!action.isEmpty()) {
            TextView go=u.text(action+" ›",13,true,R.color.ap_pine);
            go.setMinHeight(u.dp(44));
            go.setGravity(Gravity.CENTER_VERTICAL);
            // Ui.text() is full width; here it must wrap, or the title column gets no width.
            row.addView(go,new LinearLayout.LayoutParams(-2,-2));
            row.setContentDescription(title+", "+value+". "+action);
            row.setOnClickListener(v-> {
                JSONObject d=h.pageDraft("setup-money");
                try {
                    d.put("panel",panel);
                } catch(JSONException ignored) {
                }
                h.savePageDraft("setup-money",d);
                h.refreshPage();
            });
        }
        parent.addView(row);
        u.gap(parent,4);
    }
    private void closePanel() {
        JSONObject d=h.pageDraft("setup-money");
        d.remove("panel");
        h.savePageDraft("setup-money",d);
        h.refreshPage();
    }
    /** A sub-screen opened from the money screen returns there; elsewhere it finishes its own step. */
    private void stepDone(String key) {
        if("money".equals(group(current))&&"ADMIN".equals(role())&&!h.pageDraft("setup-money").optString("panel").isEmpty()) {
            h.resetCommandKey();
            closePanel();
            return;
        }
        complete(key);
    }
    private String role() {
        return h.client().account()==null?"":h.client().account().optString("role");
    }
    /** Saves ₹0 as the starting money if none was entered, notes old dues for later, then finishes every money step. */
    private void finishMoney() {
        h.savePageDraft("setup-maintenance",new JSONObject());
        boolean oldDues=h.pageDraft("setup-money").optBoolean("oldDues");
        Runnable finish=()->completeAll(MONEY_KEYS,0,()-> {
            h.clearPageDraft("setup-money");
            h.refreshPage();
        });
        Runnable later=()-> {
            if(oldDues)post("/setup/later/old_dues",new JSONObject(),x->finish.run());
            else finish.run();
        };
        get("/ops/settings",sr-> {
            if(!text((JSONObject)sr,"openingDate").isEmpty()) {
                later.run();
                return;
            }
            String date=YearMonth.now(ZoneId.of("Asia/Kolkata")).atDay(1).toString();
            post("/ops/opening",obj("date",date,"amount",0),x->later.run());
        });
    }
    /** "You're ready": the invite code is made automatically, shared in one tap, then straight to Home. */
    private void ready() {
        h.pageTitle("Setup");
        get("/invites/current",r-> {
            JSONObject inv=(JSONObject)r;
            boolean tried=h.pageDraft("setup-ready").optBoolean("tried");
            if(!inv.optBoolean("exists")&&!tried) {
                h.savePageDraft("setup-ready",obj("tried",true));
                h.requestApi("POST","/invites",command(new JSONObject()),x-> {
                    h.resetCommandKey();
                    String until=LocalDate.now(ZoneId.of("Asia/Kolkata")).plusDays(30).toString();
                    h.requestApi("PUT","/invites/current/expiry",obj("expiry",until),y->h.refreshPage());
                });
                return;
            }
            LinearLayout top=u.row();
            top.setGravity(Gravity.CENTER_VERTICAL);
            TextView tick=u.text("✓",22,true,R.color.ap_bg);
            tick.setGravity(Gravity.CENTER);
            GradientDrawable d=new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(u.color(R.color.ap_green));
            tick.setBackground(d);
            tick.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            top.addView(tick,new LinearLayout.LayoutParams(u.dp(44),u.dp(44)));
            TextView title=u.text("You're ready",24,true,R.color.ap_ink);
            title.setPadding(u.dp(12),0,0,0);
            top.addView(title);
            b.addView(top);
            u.gap(b,8);
            b.addView(u.text("Share this code so families can join. You approve each one.",13,false,R.color.ap_sub));
            u.gap(b,14);
            invite();
        });
    }
    private void header(JSONArray steps,int index,int done,int total,int percent)throws JSONException {
        String line="Step "+(index+1)+" of "+total+" · "+percent+"% complete";
        b.addView(u.text(line,12,true,R.color.ap_sub));
        u.gap(b,8);
        ProgressBar bar=new ProgressBar(u.c,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgress(Math.max(4,percent));
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(u.color(R.color.ap_pine)));
        bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(u.color(R.color.ap_line)));
        bar.setContentDescription(line);
        b.addView(bar,new LinearLayout.LayoutParams(-1,u.dp(10)));
        u.gap(b,12);
        // Numbered circles: done (tick), current (highlighted), still to do (grey).
        HorizontalScrollView scroll=new HorizontalScrollView(u.c);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout dots=u.row();
        dots.setLayoutParams(new FrameLayout.LayoutParams(-2,-2));
        for(int i=0; i<steps.length(); i++) {
            JSONObject st=steps.getJSONObject(i);
            boolean ok=st.optBoolean("done"),now=i==index;
            TextView dot=u.text(ok?"✓":String.valueOf(i+1),12,true,ok||now?R.color.ap_bg:R.color.ap_muted);
            dot.setGravity(Gravity.CENTER);
            GradientDrawable d=new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(u.color(ok?R.color.ap_green:now?R.color.ap_pine:R.color.ap_soft));
            if(now)d.setStroke(u.dp(3),u.color(R.color.ap_lime));
            dot.setBackground(d);
            dot.setContentDescription(st.optString("title")+(ok?", done":now?", current step":", to do"));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(u.dp(now?34:28),u.dp(now?34:28));
            lp.rightMargin=u.dp(6);
            dots.addView(dot,lp);
        }
        scroll.addView(dots);
        b.addView(scroll);
        u.gap(b,18);
    }
    private void finished(JSONObject s) {
        h.pageTitle("All set");
        u.state(b,R.drawable.ic_check,"You're all set","Setup is complete. Your dashboard is ready.",R.color.ap_green,R.color.ap_mint);
        u.button(b,"Open my dashboard",R.drawable.ic_home,true,()->h.openPageWithBackTarget("home","","home"));
    }
    private void step(String key) {
        switch(key) {
            case "apartment":apartment();
            break;
            case "blocks":blocks();
            break;
            case "flats":flats();
            break;
            case "payment":payment(false);
            break;
            case "maintenance":maintenance();
            break;
            case "late_fee":lateFee("late_fee",false);
            break;
            case "opening_balance":openingBalance();
            break;
            case "old_dues":yesNoScreen("old_dues","Does any flat owe money from before?","Flats that owed maintenance before you started using the app.","No old dues","Yes, add old dues","opening-dues");
            break;
            case "invite":invite();
            break;
            case "terms":terms();
            break;
            case "treasurer_rules":treasurerRules();
            break;
            case "payment_check":payment(true);
            break;
            case "late_fee_check":lateFee("late_fee_check",true);
            break;
            case "recurring":yesNoScreen("recurring","Any regular monthly expenses?","For example watchman salary, electricity or cleaning. You can add them now or later.","None for now","Add a regular expense","recurring-form");
            break;
            case "profile":profile();
            break;
            case "vehicles":yesNoScreen("vehicles","Do you have a vehicle?","Add the number so parking is easy and neighbours can reach you about it.","No vehicle","Add my vehicle","vehicle-form");
            break;
            case "how_to_pay":howToPay();
            break;
            case "stay_informed":stayInformed();
            break;
            default:
                b.addView(u.text("Update the app to continue this step.",13,false,R.color.ap_sub));
        }
    }
    // ---------- Admin steps ----------
    private void apartment() {
        get("/ops/apartment",r-> {
            JSONObject a=(JSONObject)r;
            LinearLayout c=u.card(b);
            Ui.Fields f=new Ui.Fields(u,c);
            f.field("name","Apartment name",text(a,"name"),TEXT);
            f.field("city","City",text(a,"city"),TEXT);
            f.field("address","Address",text(a,"address"),TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            f.field("pincode","PIN code",text(a,"pincode"),NUM);
            f.limit("name",80);
            f.limit("city",80);
            f.limit("address",300);
            f.limit("pincode",6);
            primary(b,"Save & continue",()-> {
                if(f.get("name").isEmpty()||f.get("city").isEmpty())throw new IllegalArgumentException("Enter the apartment name and city.");
                if(f.get("address").isEmpty())throw new IllegalArgumentException("Enter the address.");
                if(!f.get("pincode").matches("[0-9]{6}"))throw new IllegalArgumentException("Enter a 6-digit PIN code.");
                post("/ops/apartment",obj("name",f.get("name"),"city",f.get("city"),"address",f.get("address"),"pincode",f.get("pincode")),x->complete("apartment"));
            });
        });
    }
    private void blocks() {
        get("/ops/blocks",r-> {
            JSONArray existing=(JSONArray)r;
            JSONObject draft=h.pageDraft("setup-blocks");
            int start=draft.optInt("count",Math.max(1,existing.length()));
            LinearLayout c=u.card(b);
            c.addView(u.text("How many buildings or blocks?",14,true,R.color.ap_ink));
            u.gap(c,10);
            LinearLayout names=u.column();
            List<EditText> inputs=new ArrayList<>();
            Runnable[] redraw=new Runnable[1];
            String[] count=chips(c,null,new String[] {
                "1","2","3","4","5","6"
            }
            ,new String[] {
                "1","2","3","4","5","6"
            }
            ,String.valueOf(Math.min(6,start)),()->redraw[0].run());
            c.addView(names);
            Runnable draw=()-> {
                names.removeAllViews();
                inputs.clear();
                int n=Integer.parseInt(count[0]);
                if(n>1)names.addView(u.text("Block names (tap to change)",12,true,R.color.ap_sub));
                u.gap(names,6);
                Ui.Fields f=new Ui.Fields(u,names);
                for(int i=0; i<n; i++) {
                    String fallback=i<existing.length()?existing.optJSONObject(i).optString("name"):String.valueOf((char)('A'+i));
                    String value=draft.optJSONArray("names")!=null&&i<draft.optJSONArray("names").length()?draft.optJSONArray("names").optString(i):fallback;
                    EditText e=f.field("block"+i,n==1?"Building name (optional)":"Block "+(i+1),value,TEXT);
                    e.setFilters(new android.text.InputFilter[] {
                        new android.text.InputFilter.LengthFilter(20)
                    });
                    inputs.add(e);
                }
            };
            redraw[0]=draw;
            draw.run();
            primary(b,"Save & continue",()-> {
                JSONArray chosen=new JSONArray();
                Set<String> seen=new HashSet<>();
                for(EditText e:inputs) {
                    String name=e.getText().toString().trim().toUpperCase(Locale.ROOT);
                    if(name.isEmpty())name=String.valueOf((char)('A'+chosen.length()));
                    if(!name.matches("[A-Z0-9][A-Z0-9 -]{0,19}"))throw new IllegalArgumentException("Block names use letters and numbers only.");
                    if(!seen.add(name))throw new IllegalArgumentException("Each block needs a different name.");
                    chosen.put(name);
                }
                h.savePageDraft("setup-blocks",obj("count",chosen.length(),"names",chosen));
                Set<String> have=new HashSet<>();
                for(int i=0; i<existing.length(); i++)have.add(existing.optJSONObject(i).optString("name"));
                createBlocks(chosen,0,have);
            });
        });
    }
    private void createBlocks(JSONArray names,int i,Set<String> have) {
        if(i>=names.length()) {
            complete("blocks");
            return;
        }
        String name=names.optString(i);
        if(have.contains(name)) {
            createBlocks(names,i+1,have);
            return;
        }
        post("/ops/blocks",command(obj("name",name)),x-> {
            h.resetCommandKey();
            createBlocks(names,i+1,have);
        });
    }
    private void payment(boolean check) {
        get("/ops/settings",r-> {
            JSONObject s=(JSONObject)r;
            boolean ready=!text(s,"payee").isEmpty()&&(!text(s,"upi").isEmpty()||(!text(s,"account").isEmpty()&&!text(s,"ifsc").isEmpty()));
            boolean cashOnly=text(s,"upi").isEmpty()&&text(s,"account").isEmpty();
            String key=check?"payment_check":"payment";
            if(check&&cashOnly&&!h.pageDraft("setup-payment").optBoolean("edit")) {
                LinearLayout c=u.card(b);
                c.addView(u.text("Residents pay in cash",14,true,R.color.ap_ink));
                u.gap(c,4);
                c.addView(u.text("No UPI ID or bank account has been added yet. Residents pay the Admin or Treasurer in cash, and it is recorded in the app.",12,false,R.color.ap_sub));
                primary(b,"That's right",()->stepDone(key));
                secondary(b,"Add UPI or bank details",R.drawable.ic_settings,()-> {
                    h.savePageDraft("setup-payment",obj("edit",true));
                    h.refreshPage();
                });
                return;
            }
            if(check&&ready&&!h.pageDraft("setup-payment").optBoolean("edit")) {
                LinearLayout c=u.card(b);
                c.addView(u.text("Residents send money to:",12,true,R.color.ap_sub));
                u.gap(c,8);
                u.kv(c,"Payee",text(s,"payee"));
                if(!text(s,"upi").isEmpty())u.kv(c,"UPI ID",text(s,"upi"));
                if(!text(s,"account").isEmpty())u.kv(c,"Bank account",text(s,"bank")+" · "+text(s,"account")+" · "+text(s,"ifsc"));
                primary(b,"These are correct",()->stepDone("payment_check"));
                secondary(b,"Something is wrong. Fix it",R.drawable.ic_settings,()-> {
                    h.savePageDraft("setup-payment",obj("edit",true));
                    h.refreshPage();
                });
                return;
            }
            LinearLayout cash=u.card(b);
            cash.addView(u.text("Collecting cash?",14,true,R.color.ap_ink));
            u.gap(cash,4);
            cash.addView(u.text("Cash works without any details. Add UPI or a bank account now or later in Settings, and residents will see them.",12,false,R.color.ap_sub));
            secondary(b,"Cash only for now · add UPI or bank later",R.drawable.ic_wallet,()-> {
                h.savePageDraft("setup-payment",new JSONObject());
                stepDone(key);
            });
            LinearLayout c=u.card(b);
            c.addView(u.text("UPI or bank (optional)",14,true,R.color.ap_ink));
            u.gap(c,10);
            Ui.Fields f=new Ui.Fields(u,c);
            f.field("payee","Account name (association)",text(s,"payee"),TEXT);
            f.field("upi","UPI ID (for example name@okbank)",text(s,"upi"),TEXT);
            c.addView(u.text("Or a bank account",12,true,R.color.ap_sub));
            u.gap(c,6);
            f.field("bank","Bank name",text(s,"bank"),TEXT);
            f.field("account","Account number",text(s,"account"),NUM);
            f.field("ifsc","IFSC",text(s,"ifsc"),TEXT|InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
            f.limit("payee",100);
            f.limit("upi",100);
            f.limit("bank",100);
            f.limit("account",30);
            f.limit("ifsc",11);
            u.note(b,"Fill the UPI ID, or the bank account with IFSC, or both. Leave everything empty for cash only.");
            primary(b,"Save & continue",()-> {
                String upi=f.get("upi"),account=f.get("account"),ifsc=f.get("ifsc").toUpperCase(Locale.ROOT);
                if(f.get("payee").isEmpty()&&upi.isEmpty()&&account.isEmpty()&&ifsc.isEmpty()&&f.get("bank").isEmpty()) {
                    h.savePageDraft("setup-payment",new JSONObject());
                    stepDone(key);
                    return;
                }
                if(f.get("payee").isEmpty())throw new IllegalArgumentException("Enter the account name for the UPI or bank details.");
                if(upi.isEmpty()&&(account.isEmpty()||ifsc.isEmpty()))throw new IllegalArgumentException("Add a UPI ID, or a bank account with IFSC.");
                if(!upi.isEmpty()&&!upi.matches("[A-Za-z0-9._-]{2,}@[A-Za-z0-9.-]{2,}"))throw new IllegalArgumentException("Check the UPI ID, for example name@okbank.");
                if(!ifsc.isEmpty()&&!ifsc.matches("[A-Z]{4}0[A-Z0-9]{6}"))throw new IllegalArgumentException("Check the IFSC, for example HDFC0001234.");
                post("/ops/settings/payment",command(obj("payee",f.get("payee"),"upi",upi,"bank",f.get("bank"),"account",account,"ifsc",ifsc)),x-> {
                    h.savePageDraft("setup-payment",new JSONObject());
                    stepDone(key);
                });
            });
        });
    }
    private void maintenance() {
        get("/billing/rules",r-> {
            JSONArray rules=(JSONArray)r;
            if(rules.length()>0&&!h.pageDraft("setup-maintenance").optBoolean("edit")) {
                JSONObject rule=rules.getJSONObject(rules.length()-1);
                LinearLayout c=u.card(b);
                u.kv(c,"Amount per flat",Ui.money(rule.opt("amount")));
                u.kv(c,"Due day","Day "+rule.optInt("dueDay")+" of every month");
                u.kv(c,"Starts",text(rule,"effectiveMonth"));
                if(moneyRows!=null)moneyRows.run();
                primary(b,moneyRows!=null?"Finish setup":"Keep this & continue",()->maintenanceDone());
                secondary(b,"Change the amount",R.drawable.ic_settings,()-> {
                    h.savePageDraft("setup-maintenance",obj("edit",true));
                    h.refreshPage();
                });
                return;
            }
            get("/ops/flats",fr->maintenanceForm(fr instanceof JSONArray?(JSONArray)fr:new JSONArray()));
        });
    }
    /** Step 5 form: one amount for every flat (the default), or optionally different amounts by flat size. */
    private void maintenanceForm(JSONArray flatRows) {
        List<JSONObject> flats=new ArrayList<>();
        for(int i=0; i<flatRows.length(); i++) {
            JSONObject x=flatRows.optJSONObject(i);
            if(x!=null&&x.optBoolean("active",true))flats.add(x);
        }
        flats.sort(Comparator.comparing((JSONObject x)->x.optString("block")).thenComparingInt(x->x.optInt("floor")).thenComparing(x->x.optString("label")));
        int[] sizeOf=new int[flats.size()];
        int[] sizes= {
            2
        };
        String[][] names= {
            {"2BHK","3BHK","4BHK","Size 4","Size 5"}
        };
        String[][] amounts= {
            {"","","","",""}
        };
        LinearLayout c=u.card(b);
        c.addView(u.text("How much does each flat pay every month?",14,true,R.color.ap_ink));
        u.gap(c,10);
        LinearLayout same=u.column(),bySize=u.column();
        Ui.Fields f=new Ui.Fields(u,same);
        // Kept while the Admin opens a row below (payment, late fee, starting money) and comes back.
        JSONObject kept=h.pageDraft("setup-amount");
        EditText amountBox=f.field("amount","Amount per flat (₹)",kept.optString("amount"),MONEY);
        f.limit("amount",9);
        amountBox.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,int a,int n,int c) {
            }
            @Override public void onTextChanged(CharSequence s,int a,int n,int c) {
            }
            @Override public void afterTextChanged(android.text.Editable s) {
                keepAmount("amount",s.toString());
            }
        });
        Runnable[] redraw=new Runnable[1];
        String[] mode=chips(c,"Do all flats pay the same?",new String[] {
            "Yes, same for all","No, it depends on size"
        }
        ,new String[] {
            "same","size"
        }
        ,"same",()->redraw[0].run());
        c.addView(same);
        c.addView(bySize);
        redraw[0]=()-> {
            same.setVisibility("same".equals(mode[0])?View.VISIBLE:View.GONE);
            bySize.setVisibility("size".equals(mode[0])?View.VISIBLE:View.GONE);
            if("size".equals(mode[0]))sizeEditor(bySize,flats,sizeOf,sizes,names[0],amounts[0]);
        };
        redraw[0].run();
        {
            String[][] dueRef=new String[1][];
            String keptDue=kept.optString("due");
            String[] due=chips(c,"Pay by which day of the month?",new String[] {
                "5th","10th","15th","20th"
            }
            ,new String[] {
                "5","10","15","20"
            }
            ,java.util.Arrays.asList("5","10","15","20").contains(keptDue)?keptDue:"10",()->keepAmount("due",dueRef[0][0]));
            dueRef[0]=due;
            YearMonth now=YearMonth.now(ZoneId.of("Asia/Kolkata"));
            String[][] monthRef=new String[1][];
            String keptMonth=kept.optString("month");
            String[] month=chips(c,"Start from",new String[] {
                "This month","Next month"
            }
            ,new String[] {
                now.toString(),now.plusMonths(1).toString()
            }
            ,now.plusMonths(1).toString().equals(keptMonth)?keptMonth:now.toString(),()->keepAmount("month",monthRef[0][0]));
            monthRef[0]=month;
            if(moneyRows!=null)moneyRows.run();
            u.note(b,"Bills already sent are never changed later. You can change single flats any time in Money → Flat-specific rates.");
            primary(b,moneyRows!=null?"Finish setup":"Save & continue",()-> {
                if("same".equals(mode[0])) {
                    java.math.BigDecimal amount=money(f.get("amount"));
                    post("/billing/rules",obj("amount",amount,"effective",month[0],"billingDay",1,"dueDay",Integer.parseInt(due[0])),x-> {
                        h.savePageDraft("setup-maintenance",new JSONObject());
                        h.savePageDraft("setup-amount",new JSONObject());
                        maintenanceDone();
                    });
                    return;
                }
                java.math.BigDecimal[] perSize=new java.math.BigDecimal[sizes[0]];
                for(int i=0; i<sizes[0]; i++) {
                    if(names[0][i].trim().isEmpty())throw new IllegalArgumentException("Give size "+(i+1)+" a name, for example 2BHK.");
                    try {
                        perSize[i]=money(amounts[0][i]);
                    } catch(IllegalArgumentException e) {
                        throw new IllegalArgumentException("Enter the monthly amount for "+names[0][i].trim()+".");
                    }
                }
                if(flats.isEmpty())throw new IllegalArgumentException("Add your flats first.");
                int base=MaintenancePlan.baseSize(sizeOf,sizes[0]);
                List<Integer> special=MaintenancePlan.overrides(sizeOf,perSize,base);
                String batch=h.commandKey();
                post("/billing/rules",obj("amount",perSize[base],"effective",month[0],"billingDay",1,"dueDay",Integer.parseInt(due[0])),x->saveSizeRates(flats,sizeOf,perSize,names[0],special,0,month[0],batch));
            });
        }
    }
    private void keepAmount(String key,String value) {
        JSONObject d=h.pageDraft("setup-amount");
        try {
            d.put(key,value);
        } catch(JSONException ignored) {
        }
        h.savePageDraft("setup-amount",d);
    }
    /** On the Admin's money screen the amount finishes all money steps; on its own it finishes just this one. */
    private void maintenanceDone() {
        if(moneyRows!=null)finishMoney();
        else complete("maintenance");
    }
    private java.math.BigDecimal money(String text) {
        java.math.BigDecimal amount;
        try {
            amount=new java.math.BigDecimal(text.trim());
        } catch(Exception e) {
            throw new IllegalArgumentException("Enter the monthly amount, for example 2500.");
        }
        if(amount.signum()<=0)throw new IllegalArgumentException("Enter an amount greater than zero.");
        return amount;
    }
    /** Saves one flat-specific rate at a time; each request key is derived from the batch, so a retry never duplicates. */
    private void saveSizeRates(List<JSONObject> flats,int[] sizeOf,java.math.BigDecimal[] perSize,String[] names,List<Integer> special,int next,String month,String batch) {
        if(next>=special.size()) {
            h.savePageDraft("setup-maintenance",new JSONObject());
            h.savePageDraft("setup-amount",new JSONObject());
            maintenanceDone();
            return;
        }
        int i=special.get(next);
        JSONObject flat=flats.get(i);
        String key=UUID.nameUUIDFromBytes((batch+flat.optString("id")).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        post("/ops/rate-overrides",obj("flatId",flat.optString("id"),"effective",month,"amount",perSize[sizeOf[i]],"reason","Size: "+names[sizeOf[i]].trim(),"requestKey",key),
            x->saveSizeRates(flats,sizeOf,perSize,names,special,next+1,month,batch));
    }
    /** Sizes with a name and amount each, a quick "same position on every floor" assignment, then tap a flat to change it. */
    private void sizeEditor(LinearLayout box,List<JSONObject> flats,int[] sizeOf,int[] sizes,String[] names,String[] amounts) {
        box.removeAllViews();
        Runnable[] again= {
            ()->sizeEditor(box,flats,sizeOf,sizes,names,amounts)
        };
        u.gap(box,6);
        String[] count=chips(box,"How many flat sizes?",new String[] {
            "2","3","4","5"
        }
        ,new String[] {
            "2","3","4","5"
        }
        ,String.valueOf(sizes[0]),null);
        LinearLayout list=u.column();
        box.addView(list);
        Runnable[] drawSizes=new Runnable[1];
        drawSizes[0]=()-> {
            list.removeAllViews();
            for(int i=0; i<sizes[0]; i++) {
                final int k=i;
                LinearLayout row=u.row();
                EditText name=new EditText(u.c);
                name.setText(names[k]);
                name.setHint("Size name");
                name.setSingleLine(true);
                name.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1.2f));
                EditText amount=new EditText(u.c);
                amount.setText(amounts[k]);
                amount.setHint("₹ per month");
                amount.setInputType(MONEY);
                amount.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
                name.addTextChangedListener(watcher(t->names[k]=t));
                amount.addTextChangedListener(watcher(t->amounts[k]=t));
                row.addView(name);
                row.addView(amount);
                list.addView(row);
            }
        };
        drawSizes[0].run();
        // The count chips are wired after the list exists so a change can redraw it.
        LinearLayout chipRow=findChipRow(box);
        if(chipRow!=null)for(int i=0; i<chipRow.getChildCount(); i++) {
            final int n=i+2;
            View chip=chipRow.getChildAt(i);
            chip.setOnClickListener(v-> {
                sizes[0]=n;
                for(int f=0; f<sizeOf.length; f++)if(sizeOf[f]>=n)sizeOf[f]=0;
                again[0].run();
            });
        }
        if(flats.isEmpty())return;
        u.gap(box,10);
        box.addView(u.text("Same position on every floor",12,true,R.color.ap_sub));
        box.addView(u.text("Pick the size once for each flat position. You can change single flats below.",11,false,R.color.ap_muted));
        Map<String,List<Integer>> byPosition=new TreeMap<>();
        for(int i=0; i<flats.size(); i++)byPosition.computeIfAbsent(MaintenancePlan.position(flats.get(i).optString("label")),x->new ArrayList<>()).add(i);
        if(byPosition.size()<=12)for(Map.Entry<String,List<Integer>> e:byPosition.entrySet()) {
            String[] labels=new String[sizes[0]],values=new String[sizes[0]];
            for(int i=0; i<sizes[0]; i++) {
                labels[i]=names[i].trim().isEmpty()?"Size "+(i+1):names[i].trim();
                values[i]=String.valueOf(i);
            }
            int current=sizeOf[e.getValue().get(0)];
            String[][] holder=new String[1][];
            holder[0]=chips(box,"Flats ending "+e.getKey()+" ("+e.getValue().size()+")",labels,values,String.valueOf(current),()-> {
                for(int f:e.getValue())sizeOf[f]=Integer.parseInt(holder[0][0]);
                again[0].run();
            });
        }
        u.gap(box,10);
        box.addView(u.text("Tap a flat to change its size",12,true,R.color.ap_sub));
        LinearLayout row=null;
        for(int i=0; i<flats.size(); i++) {
            if(i%5==0) {
                row=u.row();
                box.addView(row);
            }
            final int k=i;
            String size=names[sizeOf[k]].trim().isEmpty()?"Size "+(sizeOf[k]+1):names[sizeOf[k]].trim();
            TextView cell=u.text(flats.get(k).optString("label")+"\n"+size,11,true,sizeOf[k]==0?R.color.ap_ink:R.color.ap_bg);
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(u.dp(4),u.dp(8),u.dp(4),u.dp(8));
            cell.setBackground(round(sizeOf[k]==0?R.color.ap_soft:R.color.ap_pine,10));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
            lp.setMargins(u.dp(2),u.dp(2),u.dp(2),u.dp(2));
            cell.setLayoutParams(lp);
            cell.setContentDescription("Flat "+flats.get(k).optString("label")+", "+size+". Tap to change.");
            cell.setOnClickListener(v-> {
                sizeOf[k]=(sizeOf[k]+1)%sizes[0];
                again[0].run();
            });
            row.addView(cell);
        }
        if(row!=null)while(row.getChildCount()<5) {
            View pad=new View(u.c);
            pad.setLayoutParams(new LinearLayout.LayoutParams(0,1,1));
            row.addView(pad);
        }
        u.gap(box,8);
        int[] perSizeCount=new int[sizes[0]];
        for(int x:sizeOf)perSizeCount[x]++;
        StringBuilder summary=new StringBuilder();
        java.math.BigDecimal total=java.math.BigDecimal.ZERO;
        boolean allPriced=true;
        for(int i=0; i<sizes[0]; i++) {
            if(summary.length()>0)summary.append(" · ");
            summary.append(names[i].trim().isEmpty()?"Size "+(i+1):names[i].trim()).append(": ").append(perSizeCount[i]);
            try {
                total=total.add(new java.math.BigDecimal(amounts[i].trim()).multiply(java.math.BigDecimal.valueOf(perSizeCount[i])));
            } catch(Exception e) {
                if(perSizeCount[i]>0)allPriced=false;
            }
        }
        box.addView(u.text(summary.toString(),12,false,R.color.ap_sub));
        if(allPriced)box.addView(u.text("Total every month: "+Ui.money(total),14,true,R.color.ap_ink));
    }
    private static LinearLayout findChipRow(LinearLayout box) {
        for(int i=0; i<box.getChildCount(); i++)if(box.getChildAt(i) instanceof HorizontalScrollView) {
            View inner=((HorizontalScrollView)box.getChildAt(i)).getChildAt(0);
            if(inner instanceof LinearLayout)return (LinearLayout)inner;
        }
        return null;
    }
    private interface TextSink {
        void set(String text);
    }
    private static android.text.TextWatcher watcher(TextSink sink) {
        return new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,int a,int b,int c) {
            }
            @Override public void onTextChanged(CharSequence s,int a,int b,int c) {
            }
            @Override public void afterTextChanged(android.text.Editable e) {
                sink.set(e.toString());
            }
        };
    }
    private void lateFee(String key,boolean check) {
        get("/ops/settings",r-> {
            JSONObject s=(JSONObject)r;
            if(check&&!h.pageDraft("setup-late").optBoolean("edit")) {
                LinearLayout c=u.card(b);
                u.kv(c,"Late fee",s.optBoolean("lateEnabled")?Ui.money(s.opt("lateFee"))+" after "+s.optInt("graceDays")+" days":"No late fee");
                u.kv(c,"Reminders",s.optBoolean("reminders")?"On":"Off");
                primary(b,"Looks right",()->stepDone(key));
                secondary(b,"Change",R.drawable.ic_settings,()-> {
                    h.savePageDraft("setup-late",obj("edit",true));
                    h.refreshPage();
                });
                return;
            }
            LinearLayout c=u.card(b);
            c.addView(u.text("Charge a late fee? (optional)",14,true,R.color.ap_ink));
            u.gap(c,10);
            LinearLayout extra=u.column();
            Ui.Fields f=new Ui.Fields(u,extra);
            f.field("lateFee","Late fee amount (₹)",s.optBoolean("lateEnabled")?text(s,"lateFee"):"",MONEY);
            f.field("graceDays","Days after the due date",String.valueOf(Math.max(0,s.optInt("graceDays",5))),NUM);
            f.limit("graceDays",2);
            String[][] lateHolder=new String[1][];
            lateHolder[0]=chips(c,null,new String[] {
                "No late fee (recommended)","Add a late fee"
            }
            ,new String[] {
                "no","yes"
            }
            ,s.optBoolean("lateEnabled")?"yes":"no",()->extra.setVisibility("yes".equals(lateHolder[0][0])?View.VISIBLE:View.GONE));
            String[] late=lateHolder[0];
            c.addView(extra);
            extra.setVisibility(s.optBoolean("lateEnabled")?View.VISIBLE:View.GONE);
            LinearLayout rc=u.card(b);
            rc.addView(u.text("Reminders",14,true,R.color.ap_ink));
            u.gap(rc,6);
            Ui.Fields rf=new Ui.Fields(u,rc);
            rf.check("reminders","Remind residents before the due date",!s.has("reminders")||s.optBoolean("reminders"));
            rf.check("dueNotify","Tell residents when a new bill is ready",!s.has("dueNotify")||s.optBoolean("dueNotify"));
            primary(b,"Save & continue",()-> {
                boolean on="yes".equals(late[0]);
                Object fee=0;
                int grace=0;
                if(on) {
                    try {
                        fee=new java.math.BigDecimal(f.get("lateFee"));
                        grace=Integer.parseInt(f.get("graceDays"));
                    } catch(Exception e) {
                        throw new IllegalArgumentException("Enter the late fee amount and the number of days.");
                    }
                    if(((java.math.BigDecimal)fee).signum()<=0)throw new IllegalArgumentException("Enter a late fee greater than zero.");
                    if(grace<0||grace>30)throw new IllegalArgumentException("Days must be between 0 and 30.");
                }
                JSONObject billing=command(obj("billVacant",!s.has("billVacant")||s.optBoolean("billVacant"),"lateEnabled",on,"lateFee",fee,"graceDays",grace));
                post("/ops/settings/billing",billing,x-> {
                    h.resetCommandKey();
                    post("/ops/settings/reminders",command(obj("reminders",rf.checked("reminders"),"dueNotify",rf.checked("dueNotify"))),y-> {
                        h.savePageDraft("setup-late",new JSONObject());
                        stepDone(key);
                    });
                });
            });
        });
    }
    private void openingBalance() {
        get("/ops/settings",r-> {
            JSONObject s=(JSONObject)r;
            if(!text(s,"openingDate").isEmpty()) {
                LinearLayout c=u.card(b);
                u.kv(c,"Existing balance",Ui.money(s.opt("openingAmount"))+" on "+text(s,"openingDate"));
                primary(b,"Continue",()->stepDone("opening_balance"));
                return;
            }
            LinearLayout c=u.card(b);
            c.addView(u.text("How much money does the association have today?",14,true,R.color.ap_ink));
            u.gap(c,4);
            c.addView(u.text("Cash in hand plus the bank balance. Reports and the cashbook start from this amount.",12,false,R.color.ap_sub));
            u.gap(c,12);
            Ui.Fields f=new Ui.Fields(u,c);
            f.field("amount","Amount (₹)","",MONEY);
            f.limit("amount",12);
            String date=YearMonth.now(ZoneId.of("Asia/Kolkata")).atDay(1).toString();
            u.note(b,"This is counted from "+date+". It can be set only once; later corrections are recorded as income or expense.");
            primary(b,"Save & continue",()-> {
                java.math.BigDecimal amount;
                try {
                    amount=new java.math.BigDecimal(f.get("amount"));
                } catch(Exception e) {
                    throw new IllegalArgumentException("Enter the amount, or tap Starting from ₹0.");
                }
                if(amount.signum()<0)throw new IllegalArgumentException("The amount cannot be negative.");
                post("/ops/opening",obj("date",date,"amount",amount),x->stepDone("opening_balance"));
            });
            secondary(b,"Starting from ₹0",R.drawable.ic_wallet,()->post("/ops/opening",obj("date",date,"amount",0),x->stepDone("opening_balance")));
        });
    }
    /** "No" completes the step; "Yes" opens the real screen and comes back here with a Done button. */
    private void yesNoScreen(String key,String question,String detail,String no,String yes,String route) {
        LinearLayout c=u.card(b);
        c.addView(u.text(question,14,true,R.color.ap_ink));
        u.gap(c,4);
        c.addView(u.text(detail,12,false,R.color.ap_sub));
        boolean visited=h.pageDraft("setup-visit").optString("key").equals(key);
        if(visited) {
            u.gap(b,6);
            u.note(b,"Added what you need? Tap Done. You can always add more later.");
            primary(b,"Done, continue",()-> {
                h.savePageDraft("setup-visit",new JSONObject());
                complete(key);
            });
            secondary(b,yes+" (another)",R.drawable.ic_plus,()->open(key,route));
            return;
        }
        primary(b,no,()->complete(key));
        secondary(b,yes,R.drawable.ic_plus,()->open(key,route));
    }
    private void open(String key,String route) {
        h.savePageDraft("setup-visit",obj("key",key));
        h.openPageWithBackTarget(route,"","setup");
    }
    private void invite() {
        get("/invites/current",r-> {
            JSONObject inv=(JSONObject)r;
            if(!inv.optBoolean("valid")||!inv.optBoolean("codeAvailable")) {
                LinearLayout c=u.card(b);
                c.addView(u.text("Create your apartment's invite code",14,true,R.color.ap_ink));
                u.gap(c,4);
                c.addView(u.text("Residents enter this code in the app to join. You approve each one.",12,false,R.color.ap_sub));
                primary(b,"Create invite code",()->h.requestApi("POST","/invites",command(new JSONObject()),x-> {
                    h.resetCommandKey();
                    String until=LocalDate.now(ZoneId.of("Asia/Kolkata")).plusDays(30).toString();
                    h.requestApi("PUT","/invites/current/expiry",obj("expiry",until),y->h.refreshPage());
                }));
                return;
            }
            String code=inv.optString("code");
            LinearLayout box=u.column();
            box.setPadding(u.dp(18),u.dp(18),u.dp(18),u.dp(18));
            box.setBackground(round(R.color.ap_pine,18));
            TextView label=u.text("Invite code",11,true,R.color.ap_bg);
            box.addView(label);
            TextView big=u.text(code,26,true,R.color.ap_bg);
            big.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);
            big.setTextIsSelectable(true);
            box.addView(big);
            box.addView(u.text("Valid until "+inv.optString("expiresOn"),11,false,R.color.ap_bg));
            b.addView(box);
            u.gap(b,12);
            String apartment=h.client().account()==null?"our apartment":h.client().account().optString("apartmentName","our apartment");
            String message="Join *"+apartment+"* in ApartmentCare.\n1. Install the app: "+PLAY_LINK+"\n2. Tap Join with invite and enter code: *"+code+"*\n3. Choose your flat. The Admin will approve you.\nCode valid until "+inv.optString("expiresOn")+".";
            primary(b,"Share with residents",()->h.activity().startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,message),"Share invite")));
            u.note(b,"Tip: share it in your apartment WhatsApp group. Your Home screen shows what to do next, such as approving families and choosing a Treasurer.");
            // Straight to Home: no separate "All set" screen after this one.
            secondary(b,"Go to my dashboard",R.drawable.ic_home,()->post("/setup/steps/invite/complete",new JSONObject(),x-> {
                h.resetCommandKey();
                h.clearPageDraft("setup-ready");
                h.openPageWithBackTarget("home","","home");
            }));
        });
    }
    // ---------- Treasurer and resident steps ----------
    private void terms() {
        LinearLayout c=u.card(b);
        String[][] points= {
            {"Your details","Your name, mobile number and flat are shared only with your apartment's Admin and Treasurer."},
            {"Money","The app does not move money. You pay the association directly; the Treasurer confirms it."},
            {"Your choice","You can delete your account anytime from More → Profile."}
        };
        for(String[] p:points) {
            c.addView(u.text(p[0],14,true,R.color.ap_ink));
            c.addView(u.text(p[1],12,false,R.color.ap_sub));
            u.gap(c,10);
        }
        Ui.Fields f=new Ui.Fields(u,c);
        f.check("agree","I agree to the Terms and Privacy Policy",false);
        primary(b,"Agree & continue",()-> {
            if(!f.checked("agree"))throw new IllegalArgumentException("Tick the box to agree.");
            complete("terms");
        });
    }
    private void treasurerRules() {
        String[][] rules= {
            {"Share the money work","Any Admin or Treasurer can approve payments, including ones they recorded. Those receipts say Self-approved."},
            {"Always check the statement","Before approving, match the amount and reference with the bank or UPI statement."},
            {"Never delete, always correct","Mistakes are fixed with a reversal and a reason, so the books stay honest."}
        };
        for(String[] r:rules) {
            LinearLayout c=u.card(b);
            c.addView(u.text(r[0],14,true,R.color.ap_ink));
            u.gap(c,3);
            c.addView(u.text(r[1],12,false,R.color.ap_sub));
        }
        primary(b,"I understand",()->complete("treasurer_rules"));
    }
    private void profile() {
        get("/me",r-> {
            JSONObject me=(JSONObject)r;
            LinearLayout c=u.card(b);
            Ui.Fields f=new Ui.Fields(u,c);
            f.field("name","Your name",text(me,"name"),TEXT);
            f.field("email","Email (optional)",text(me,"email"),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
            f.limit("name",80);
            f.limit("email",120);
            JSONObject account=h.client().account();
            if(account!=null)u.kv(c,"Apartment",account.optString("apartmentName"));
            u.kv(c,"Mobile",text(me,"mobile"));
            primary(b,"Save & continue",()-> {
                if(f.get("name").isEmpty())throw new IllegalArgumentException("Enter your name.");
                post("/ops/profile",obj("name",f.get("name"),"email",f.get("email")),x->complete("profile"));
            });
        });
    }
    private void howToPay() {
        get("/ops/settings",r-> {
            JSONObject s=(JSONObject)r;
            String[][] steps= {
                {"1  See your bill","Open Dues at the bottom. Each month's bill shows the amount and due date."},
                {"2  Pay the association","Pay in cash to your Admin or Treasurer, or use the UPI or bank details below. The app never takes money."},
                {"3  Tap \"I've paid\"","Enter the amount and reference. You get a receipt once the Treasurer confirms it."}
            };
            for(String[] st:steps) {
                LinearLayout c=u.card(b);
                c.addView(u.text(st[0],14,true,R.color.ap_ink));
                u.gap(c,3);
                c.addView(u.text(st[1],12,false,R.color.ap_sub));
            }
            LinearLayout pay=u.card(b);
            pay.addView(u.text("Association payment details",12,true,R.color.ap_sub));
            u.gap(pay,6);
            if(text(s,"upi").isEmpty()&&text(s,"account").isEmpty())pay.addView(u.text("Cash only for now. Pay your Admin or Treasurer, then tap \"I've paid\" and choose Cash.",12,false,R.color.ap_muted));
            else {
                u.kv(pay,"Payee",text(s,"payee"));
                if(!text(s,"upi").isEmpty())u.kv(pay,"UPI ID",text(s,"upi"));
                if(!text(s,"account").isEmpty())u.kv(pay,"Bank",text(s,"bank")+" · "+text(s,"account")+" · "+text(s,"ifsc"));
            }
            primary(b,"Got it",()->complete("how_to_pay"));
        });
    }
    private void stayInformed() {
        String[][] items= {
            {"Notices","Community → Notices. Important news from your Admin."},
            {"Report an issue","Issues → Report. Water, lift, power or anything in the building."},
            {"The bell","Top of Home. Approvals, bills and replies show up here."}
        };
        int[] icons= {
            R.drawable.ic_notice,R.drawable.ic_tools,R.drawable.ic_bell
        };
        LinearLayout c=u.card(b);
        for(int i=0; i<items.length; i++)u.iconRow(c,items[i][0],items[i][1],icons[i],()-> { });
        u.note(b,"Alerts come inside the app. Open it to see what's new.");
        primary(b,"Finish",()->complete("stay_informed"));
    }
    // ---------- Admin: where every flat stands ----------
    private void members() {
        h.pageTitle("Members setup");
        get("/setup/members",r-> {
            JSONArray rows=(JSONArray)r;
            int ready=0,joined=0;
            for(int i=0; i<rows.length(); i++) {
                String st=rows.getJSONObject(i).optString("state");
                if(st.equals("COMPLETE"))ready++;
                if(st.equals("COMPLETE")||st.equals("IN_PROGRESS"))joined++;
            }
            u.hero(b,"Flats ready",ready+" of "+rows.length(),joined+" joined · "+(rows.length()-joined)+" still to join or approve");
            LinearLayout c=u.card(b);
            for(int i=0; i<rows.length(); i++) {
                JSONObject m=rows.getJSONObject(i);
                String st=m.optString("state");
                String label=st.equals("NOT_JOINED")?"Not joined":st.equals("WAITING_APPROVAL")?"Waiting for your approval":st.equals("IN_PROGRESS")?"Setup "+m.optInt("stepsDone")+" of "+m.optInt("stepsTotal"):"Setup complete";
                String who=m.isNull("name")?"—":m.optString("name");
                u.statusIconRow(c,m.optString("label"),label,who,st.equals("COMPLETE")?R.drawable.ic_check:st.equals("NOT_JOINED")?R.drawable.ic_home:R.drawable.ic_user,st.equals("WAITING_APPROVAL")?()->h.openPage("join-requests",""):null);
            }
            u.button(b,"Share the invite again",R.drawable.ic_users,false,()->h.openPage("invite",""));
        });
    }
    // ---------- flat generator ----------
    private void flats() {
        get("/ops/blocks",br-> {
            JSONArray blocks=(JSONArray)br;
            get("/ops/flats",fr-> {
                JSONArray current=(JSONArray)fr;
                new FlatGenerator(h,u,b,blocks,current,this::saveFlats,()->complete("flats")).show();
            });
        });
    }
    private void saveFlats(JSONArray flats) {
        post("/ops/flats/bulk",command(obj("flats",flats)),x-> {
            h.resetCommandKey();
            h.clearPageDraft("setup-flats");
            complete("flats");
        });
    }
}
