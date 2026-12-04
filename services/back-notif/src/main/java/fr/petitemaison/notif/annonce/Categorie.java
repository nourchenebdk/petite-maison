package fr.petitemaison.notif.annonce;

/**
 * Catégories d'annonce, telles que back-troc les publie dans l'événement troc.annonce-publiee.
 * Copie du contrat (pas de dépendance au code de back-troc) : une catégorie inconnue rend
 * l'événement illisible, qui part alors en DLQ au lieu d'être ignoré en silence.
 */
public enum Categorie {
    FIGURINE,
    BD,
    BLURAY_DVD,
    JEU_DE_SOCIETE,
    LIVRE,
    AFFICHE,
    AUTRE
}
