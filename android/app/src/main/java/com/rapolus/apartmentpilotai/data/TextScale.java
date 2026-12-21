package com.rapolus.apartmentpilotai.data;

/**
 * Text sizes are one step larger than the reference on phones so body and detail text read
 * comfortably. On tablets (600dp and wider) small text is a further step larger for arm's length.
 * Large display text (above 18sp) is left as designed.
 */
public final class TextScale {
    private TextScale() {}
    public static float size(float sp,int screenWidthDp) {
        if(sp>18)return sp;
        if(!TabletPolicy.split(screenWidthDp))return sp+1;
        if(sp<=13)return sp+2;
        return sp+1;
    }
}
