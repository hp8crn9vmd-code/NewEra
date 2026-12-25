package com.newera.launcher.core;

import com.headswap.desk.component.api.WorkspaceBounds;
import com.headswap.desk.component.api.ProfileContract;
import java.util.Arrays;

/** Converts verified parent coordinates to a conservative, local catalog rectangle. */
public final class CatalogConfirmation {
    private CatalogConfirmation() {}
    public record Applied(int left, int top, int width, int height) {}

    public static Applied measure(int edge,int thickness,int localWidth,int localHeight,int ratio,boolean leading,
                                  int[] dock,int[] content,int[] app,int[] catalog) {
        if (!rect(app) || !rect(catalog) || !rect(content)) return null;
        // Verify the outer partition using the existing single-app validation.
        if (WorkspaceConfirmation.confirmedThickness(edge,thickness,localWidth,localHeight,false,ratio,
                dock,content,content,null)==0) return null;
        var c=new WorkspaceBounds.Rect(content[0],content[1],content[2],content[3]);
        var p=CatalogWorkspace.measure(c,ratio,leading,ProfileContract.CATALOG_MIN_PANE_PX,ProfileContract.CATALOG_MIN_PANE_PX);
        if(p==null || !Arrays.equals(app,wire(p.app())) || !Arrays.equals(catalog,wire(p.catalog()))) return null;
        long pw=Math.max((long)dock[0]+dock[2],(long)content[0]+content[2]);
        long ph=Math.max((long)dock[1]+dock[3],(long)content[1]+content[3]);
        int ox=edge==2?thickness:0, oy=edge==1?thickness:0;
        int maxW=localWidth-((edge==2||edge==3)?thickness:0);
        int maxH=localHeight-((edge==0||edge==1)?thickness:0);
        int x=Math.max(0,(int)(((long)catalog[0]*localWidth+pw-1)/pw)-ox);
        int y=Math.max(0,(int)(((long)catalog[1]*localHeight+ph-1)/ph)-oy);
        int right=Math.min(maxW,(int)(((long)catalog[0]+catalog[2])*localWidth/pw)-ox);
        int bottom=Math.min(maxH,(int)(((long)catalog[1]+catalog[3])*localHeight/ph)-oy);
        return right>x && bottom>y ? new Applied(x,y,right-x,bottom-y) : null;
    }
    private static boolean rect(int[] r){return r!=null&&r.length==4&&r[0]>=0&&r[1]>=0&&r[2]>0&&r[3]>0;}
    private static int[] wire(WorkspaceBounds.Rect r){return new int[]{r.left(),r.top(),r.width(),r.height()};}
}
