/**
 * Customer modülü: bankanın müşterileri (şimdilik yalnızca bireysel müşteriler).
 * <p>
 * İç yapı {@code account} modülüyle aynıdır: {@code api} → {@code application} → {@code domain};
 * {@code infrastructure} portları uygular. Bu modül başka hiçbir iş modülünü tanımaz:
 * hesaplar ve ileride eklenecek kullanıcılar müşteriye başvurur, tersi olmaz.
 */
package de.kontower.kontower.customer;
