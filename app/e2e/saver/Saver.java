package e2e.saver;

import android.app.assist.AssistStructure;
import android.os.CancellationSignal;
import android.service.autofill.*;
import android.util.Log;
import android.view.autofill.AutofillId;
import java.util.ArrayList;
import java.util.List;

/** Offers to save whatever is typed, and writes down who it was asked about. */
public class Saver extends AutofillService {
    static void fields(AssistStructure.ViewNode n, List<AutofillId> to) {
        if (n.getClassName() != null && n.getClassName().endsWith("EditText")) {
            to.add(n.getAutofillId());
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            fields(n.getChildAt(i), to);
        }
    }

    @Override
    public void onFillRequest(FillRequest r, CancellationSignal c, FillCallback done) {
        AssistStructure s = r.getFillContexts().get(r.getFillContexts().size() - 1).getStructure();
        List<AutofillId> ids = new ArrayList<>();
        for (int i = 0; i < s.getWindowNodeCount(); i++) {
            fields(s.getWindowNodeAt(i).getRootViewNode(), ids);
        }
        Log.i("E2eSaver", "asked by " + s.getActivityComponent().getPackageName() + ", "
                + ids.size() + " fields");
        done.onSuccess(ids.isEmpty() ? null : new FillResponse.Builder().setSaveInfo(
                new SaveInfo.Builder(SaveInfo.SAVE_DATA_TYPE_PASSWORD)
                        .setOptionalIds(ids.toArray(new AutofillId[0])).build()).build());
    }

    @Override
    public void onSaveRequest(SaveRequest r, SaveCallback done) {
        done.onSuccess();
    }
}
