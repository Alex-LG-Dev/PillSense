package com.equipo5.pillsense;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Filter;
import android.widget.Filterable;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Adaptador de la lista desplegable del campo "Nombre" (T101).
 * Busca sin tener en cuenta tildes ni mayúsculas. Con el campo vacío enseña toda la lista.
 */
public class SugerenciasMedicamentoAdapter extends BaseAdapter implements Filterable {

    private final Context ctx;
    private final List<MedicamentoComun> todos;
    private List<MedicamentoComun> visibles;

    public SugerenciasMedicamentoAdapter(Context ctx, List<MedicamentoComun> todos) {
        this.ctx = ctx;
        this.todos = todos;
        this.visibles = todos;
    }

    @Override
    public int getCount() { return visibles.size(); }

    @Override
    public MedicamentoComun getItem(int posicion) { return visibles.get(posicion); }

    @Override
    public long getItemId(int posicion) { return posicion; }

    @Override
    public View getView(int posicion, View fila, ViewGroup padre) {
        if (fila == null) {
            fila = LayoutInflater.from(ctx).inflate(R.layout.item_sugerencia_medicamento, padre, false);
        }
        MedicamentoComun med = getItem(posicion);
        ((TextView) fila.findViewById(R.id.tvSugerenciaNombre))
                .setText(ctx.getString(R.string.med_sugerencia_nombre, med.getNombre(), med.getDosis()));
        ((TextView) fila.findViewById(R.id.tvSugerenciaForma))
                .setText(ctx.getString(R.string.med_sugerencia_forma, med.getForma()));
        return fila;
    }

    // Un solo filtro: así cada búsqueda nueva cancela la anterior que aún no ha terminado
    private final Filter filtro = crearFiltro();

    @Override
    public Filter getFilter() { return filtro; }

    private Filter crearFiltro() {
        return new Filter() {
            @Override
            protected FilterResults performFiltering(CharSequence texto) {
                String buscado = CatalogoMedicamentos.normalizar(texto == null ? "" : texto.toString());
                List<MedicamentoComun> encontrados;
                if (buscado.isEmpty()) {
                    // Sin texto: se enseña toda la lista para poder elegir sin buscar
                    encontrados = todos;
                } else {
                    String[] palabras = buscado.split(" ");
                    encontrados = new ArrayList<>();
                    for (MedicamentoComun med : todos) {
                        if (med.coincide(palabras)) encontrados.add(med);
                    }
                }
                FilterResults resultados = new FilterResults();
                resultados.values = encontrados;
                resultados.count = encontrados.size();
                return resultados;
            }

            @Override
            @SuppressWarnings("unchecked")
            protected void publishResults(CharSequence texto, FilterResults resultados) {
                visibles = (List<MedicamentoComun>) resultados.values;
                if (resultados.count > 0) {
                    notifyDataSetChanged();
                } else {
                    notifyDataSetInvalidated();
                }
            }

            /** Al elegir una opción, en el campo "Nombre" se escribe solo el nombre (sin la dosis). */
            @Override
            public CharSequence convertResultToString(Object resultado) {
                return ((MedicamentoComun) resultado).getNombre();
            }
        };
    }
}
