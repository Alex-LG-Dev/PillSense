package com.equipo5.pillsense;

import android.content.Context;
import android.content.res.ColorStateList;
import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Lista de la pantalla Avisos: título, cuándo pasó y el texto del aviso. */
public class AvisoAdapter extends RecyclerView.Adapter<AvisoAdapter.AvisoViewHolder> {

    private final List<Aviso> avisos = new ArrayList<>();
    private final SimpleDateFormat formatoHora = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final SimpleDateFormat formatoFecha = new SimpleDateFormat("d MMM, HH:mm", new Locale("es", "ES"));

    public void actualizar(List<Aviso> nuevos) {
        avisos.clear();
        avisos.addAll(nuevos);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public AvisoViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View fila = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_aviso, parent, false);
        return new AvisoViewHolder(fila);
    }

    @Override
    public void onBindViewHolder(@NonNull AvisoViewHolder holder, int position) {
        Context ctx = holder.itemView.getContext();
        Aviso aviso = avisos.get(position);

        holder.tvTitulo.setText(aviso.titulo());
        holder.tvTexto.setText(aviso.texto != null ? aviso.texto : "");
        holder.tvCuando.setText(cuando(aviso.momento));

        // Los de hoy van en azul para que se vean nada más entrar (como en el diseño)
        boolean deHoy = DateUtils.isToday(aviso.momento);
        int fondo = ContextCompat.getColor(ctx, deHoy ? R.color.azul_pillsense : R.color.fondo_tarjeta);
        int texto = ContextCompat.getColor(ctx, deHoy ? R.color.white : R.color.texto_principal);
        holder.itemView.setBackgroundTintList(ColorStateList.valueOf(fondo));
        holder.tvTitulo.setTextColor(texto);
        holder.tvTexto.setTextColor(texto);
        holder.tvCuando.setTextColor(texto);
    }

    @Override
    public int getItemCount() {
        return avisos.size();
    }

    private String cuando(long momento) {
        Date fecha = new Date(momento);
        if (DateUtils.isToday(momento)) return "Hoy " + formatoHora.format(fecha);
        if (DateUtils.isToday(momento + DateUtils.DAY_IN_MILLIS)) return "Ayer " + formatoHora.format(fecha);
        return formatoFecha.format(fecha);
    }

    static class AvisoViewHolder extends RecyclerView.ViewHolder {
        final TextView tvTitulo, tvCuando, tvTexto;

        AvisoViewHolder(@NonNull View fila) {
            super(fila);
            tvTitulo = fila.findViewById(R.id.tvTituloAviso);
            tvCuando = fila.findViewById(R.id.tvCuandoAviso);
            tvTexto = fila.findViewById(R.id.tvTextoAviso);
        }
    }
}
