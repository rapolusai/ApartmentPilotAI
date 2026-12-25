package com.rapolus.apartmentpilotai.ui;
import android.widget.*;
import com.rapolus.apartmentpilotai.R;
import org.json.*;
import java.util.*;
/**
 * "Do you live in this apartment?" for an Admin or Treasurer: links their one login to the flat they live in, so
 * they see and pay their own maintenance. Used at the end of the setup flats screen and from My profile.
 * The server lists only flats nobody else holds and re-checks the choice.
 */
public final class MyFlat {
    /** Tip key saved when the Admin or Treasurer says they do not live here. */
    public static final String NONE_TIP="myflat-none";
    private MyFlat() {
    }
    static void picker(FeatureHost h,LinearLayout parent,String saveLabel,Runnable done) {
        picker(h,parent,saveLabel,true,done);
    }
    static void picker(FeatureHost h,LinearLayout parent,String saveLabel,boolean inSetup,Runnable done) {
        Ui u=h.components();
        h.requestApi("GET","/ops/my-flat",null,r-> {
            JSONObject state=(JSONObject)r;
            JSONArray choices=state.optJSONArray("choices");
            String current=state.isNull("flatId")?"":state.optString("flatId");
            List<String> labels=new ArrayList<>(),ids=new ArrayList<>();
            // The current flat goes first so the dropdown opens on it.
            for(int i=0; choices!=null&&i<choices.length(); i++) {
                JSONObject f=choices.getJSONObject(i);
                if(f.optString("id").equals(current)) {
                    labels.add(0,f.optString("label"));
                    ids.add(0,f.optString("id"));
                } else {
                    labels.add(f.optString("label"));
                    ids.add(f.optString("id"));
                }
            }
            LinearLayout c=u.card(parent);
            c.addView(u.text("Do you live in this apartment?",16,true,R.color.ap_ink));
            u.gap(c,4);
            c.addView(u.text(inSetup?"Pick your flat to see and pay your own maintenance here. You can change this later in My profile.":"Pick your flat to see and pay your own maintenance on Home.",12,false,R.color.ap_sub));
            u.gap(c,10);
            RadioGroup group=new RadioGroup(u.c);
            RadioButton yes=new RadioButton(u.c),no=new RadioButton(u.c);
            yes.setId(android.view.View.generateViewId());
            no.setId(android.view.View.generateViewId());
            yes.setText("Yes, my flat is");
            no.setText("No, I only manage it");
            for(RadioButton rb:new RadioButton[] {
                yes,no
            }) {
                rb.setTextSize(u.sp(14));
                rb.setTextColor(u.color(R.color.ap_ink));
                rb.setMinHeight(u.dp(44));
            }
            group.addView(yes);
            LinearLayout pick=u.column();
            Ui.Fields f=new Ui.Fields(u,pick);
            f.select("flat","Your flat",labels.toArray(new String[0]),ids.toArray(new String[0]));
            group.addView(pick);
            group.addView(no);
            c.addView(group);
            boolean none=labels.isEmpty();
            if(none)c.addView(u.text("Every flat already has an account. Ask the family in your flat, or free your flat first.",12,false,R.color.ap_muted));
            if(!none&&(!current.isEmpty()||h.isAdmin()))yes.setChecked(true);
            else no.setChecked(true);
            yes.setEnabled(!none);
            pick.setVisibility(yes.isChecked()?android.view.View.VISIBLE:android.view.View.GONE);
            group.setOnCheckedChangeListener((g,checked)->pick.setVisibility(checked==yes.getId()?android.view.View.VISIBLE:android.view.View.GONE));
            u.button(parent,saveLabel,R.drawable.ic_check,true,()-> {
                String flat=yes.isChecked()?f.get("flat"):"";
                JSONObject body=new JSONObject();
                try {
                    body.put("flatId",flat);
                } catch(JSONException e) {
                    throw new IllegalStateException(e);
                }
                h.requestApi("POST","/ops/my-flat",body,x-> {
                    JSONObject saved=(JSONObject)x;
                    JSONObject account=h.client().account();
                    account.put("flatId",saved.isNull("flatId")?JSONObject.NULL:saved.optString("flatId"));
                    h.client().updateAccount(account);
                    // "I only manage it" is remembered on the server, so Home stops asking on every phone.
                    if(saved.isNull("flatId"))h.client().call("POST","/setup/tips/"+NONE_TIP+"/seen",new JSONObject(),(y,e)-> { });
                    done.run();
                });
            });
        });
    }
}
